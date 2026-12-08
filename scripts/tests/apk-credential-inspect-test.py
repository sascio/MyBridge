#!/usr/bin/env python3
"""Prove the APK credential inspector can tell a broken build from a working one.

The inspector exists because the previous gate read the generated Kotlin and
declared the build healthy while the installed APK reported every provider as
unconfigured. These tests build synthetic DEX files whose string tables match the
two real shapes:

  * BROKEN  -- the map is keyed by "TRAKT_CLIENT_ID" while the resolver looks up
               "trakt_client_id", so no value is ever found.
  * WORKING -- the map is keyed by "trakt_client_id" and the value sits beside it.

If the inspector ever reports both as healthy it has reproduced the original bug.

No real credential appears here; the synthetic values are obviously fake.
"""
import json
import struct
import subprocess
import sys
import tempfile
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
SCRIPT = REPO / ".github/apk-credential-inspect.py"

failures = []


def check(name, condition, detail=""):
    if condition:
        print(f"  ok   {name}")
    else:
        print(f"  FAIL {name}" + (f": {detail}" if detail else ""))
        failures.append(name)


def uleb128(value):
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        if value:
            out.append(byte | 0x80)
        else:
            out.append(byte)
            return bytes(out)


def build_dex(strings):
    """A minimal but structurally valid DEX with only string_ids/string_data."""
    header_size = 0x70
    string_ids_off = header_size
    string_ids_size = len(strings)
    data_off = string_ids_off + string_ids_size * 4

    data = bytearray()
    offsets = []
    for text in strings:
        encoded = text.encode("utf-8")
        offsets.append(data_off + len(data))
        data += uleb128(len(encoded)) + encoded + b"\x00"
    # 4-byte align the file as real DEX files are.
    while (data_off + len(data)) % 4:
        data += b"\x00"

    header = bytearray(header_size)
    header[0:8] = b"dex\n035\x00"
    struct.pack_into("<I", header, 0x20, len(data_off.to_bytes(4, "little")) + 0)  # placeholder
    struct.pack_into("<II", header, 0x38, string_ids_size, string_ids_off)
    struct.pack_into("<II", header, 0x40, 0, 0)  # type ids
    struct.pack_into("<II", header, 0x48, 0, 0)  # proto ids
    struct.pack_into("<II", header, 0x50, 0, 0)  # field ids
    struct.pack_into("<II", header, 0x58, 0, 0)  # method ids
    struct.pack_into("<II", header, 0x60, 0, 0)  # class defs
    struct.pack_into("<I", header, 0x68, data_off + 0)  # data size placeholder
    struct.pack_into("<I", header, 0x6C, data_off)     # data off

    ids = b"".join(struct.pack("<I", off) for off in offsets)
    return bytes(header) + ids + bytes(data)


def run_inspector(dex_path, *extra):
    out = dex_path.parent / "out.json"
    result = subprocess.run(
        [sys.executable, str(SCRIPT), "--dex-file", str(dex_path), "--json", str(out), *extra],
        capture_output=True, text=True, check=False,
    )
    report = json.loads(out.read_text()) if out.is_file() else []
    return result, report


BROKEN_STRINGS = [
    "Lcom/nuvio/app/core/build/IntegrationCredentialBuildConfig;",
    "TRAKT_CLIENT_ID", "synth-trakt-value-111",
    "SIMKL_CLIENT_ID", "synth-simkl-value-222",
    "MDBLIST_CLIENT_ID", "synth-mdblist-value-333",
    "TRAKT_CLIENT_SECRET", "",
]

WORKING_STRINGS = [
    "Lcom/nuvio/app/core/build/IntegrationCredentialBuildConfig;",
    "trakt_client_id", "synth-trakt-value-111",
    "simkl_client_id", "synth-simkl-value-222",
    "mdblist_client_id", "synth-mdblist-value-333",
    "trakt_client_secret", "",
]


def test_broken_build_is_visible():
    with tempfile.TemporaryDirectory() as tmp:
        dex = Path(tmp) / "classes.dex"
        dex.write_bytes(build_dex(BROKEN_STRINGS))
        result, report = run_inspector(dex)
        check("inspector runs", result.returncode == 0, result.stdout + result.stderr)
        entry = report[0]
        check("upper-case keys are seen",
              entry["build_names"]["TRAKT_CLIENT_ID"]["present"])
        check("the storage ids the resolver reads are absent",
              not entry["storage_ids"]["trakt_client_id"]["present"])


def test_working_build_is_recognised():
    with tempfile.TemporaryDirectory() as tmp:
        dex = Path(tmp) / "classes.dex"
        dex.write_bytes(build_dex(WORKING_STRINGS))
        result, report = run_inspector(dex)
        entry = report[0]
        # Only the ids that were actually emitted can be present; the point is
        # that the resolver's key shape appears at all.
        present = [name for name, info in entry["storage_ids"].items() if info["present"]]
        check("the resolver's key shape is present",
              {"trakt_client_id", "simkl_client_id", "mdblist_client_id"} <= set(present),
              present)
        check("upper-case keys absent in a correct build",
              not any(v["present"] for v in entry["build_names"].values()))


def test_values_are_never_printed():
    with tempfile.TemporaryDirectory() as tmp:
        dex = Path(tmp) / "classes.dex"
        dex.write_bytes(build_dex(BROKEN_STRINGS))
        result, report = run_inspector(dex)
        for secret in ("synth-trakt-value-111", "synth-simkl-value-222",
                       "synth-mdblist-value-333"):
            check(f"{secret} not printed", secret not in result.stdout)
        check("shape is reported instead",
              "digits(" in result.stdout or "token-like(" in result.stdout
              or "value_shapes=" in result.stdout, result.stdout)


def test_empty_value_is_distinguishable_from_present():
    with tempfile.TemporaryDirectory() as tmp:
        dex = Path(tmp) / "classes.dex"
        dex.write_bytes(build_dex(BROKEN_STRINGS))
        _, report = run_inspector(dex)
        entry = report[0]["build_names"]
        check("a populated key reports a non-empty neighbour",
              entry["TRAKT_CLIENT_ID"]["has_non_empty_neighbour"])
        check("an empty key reports only empty neighbours",
              "empty" in entry["TRAKT_CLIENT_SECRET"]["neighbouring_value_shapes"]
              or not entry["TRAKT_CLIENT_SECRET"]["has_non_empty_neighbour"])


def test_the_gate_fails_a_build_whose_map_is_unreadable():
    """The exact 0.1.22 shape: keys present, runtime ids absent, hashed values present."""
    with tempfile.TemporaryDirectory() as tmp:
        dex = Path(tmp) / "classes.dex"
        dex.write_bytes(build_dex(BROKEN_STRINGS))
        result, _ = run_inspector(dex, "--require-resolvable")
        check("the unreadable map fails the gate", result.returncode == 1, result.stdout)
        check("the failure explains the key-shape mismatch",
              "key shape" in result.stdout, result.stdout)


def test_the_gate_passes_a_build_whose_map_is_readable():
    with tempfile.TemporaryDirectory() as tmp:
        dex = Path(tmp) / "classes.dex"
        dex.write_bytes(build_dex(WORKING_STRINGS))
        result, _ = run_inspector(dex, "--require-resolvable")
        check("a readable map passes the gate", result.returncode == 0, result.stdout)


def test_the_gate_requires_the_ids_the_providers_need():
    with tempfile.TemporaryDirectory() as tmp:
        dex = Path(tmp) / "classes.dex"
        dex.write_bytes(build_dex(WORKING_STRINGS))
        ok, _ = run_inspector(dex, "--require", "trakt_client_id", "--require", "simkl_client_id")
        check("present required ids pass", ok.returncode == 0, ok.stdout)
        missing, _ = run_inspector(dex, "--require", "wetrakr_client_id")
        check("an absent required id fails", missing.returncode == 1, missing.stdout)
        check("the absent id is named", "wetrakr_client_id" in missing.stdout)


def test_the_gate_does_not_print_values():
    with tempfile.TemporaryDirectory() as tmp:
        dex = Path(tmp) / "classes.dex"
        dex.write_bytes(build_dex(BROKEN_STRINGS))
        result, _ = run_inspector(dex, "--require-resolvable")
        for secret in ("synth-trakt-value-111", "synth-simkl-value-222"):
            check(f"{secret} absent from a failing gate's output", secret not in result.stdout)


def main():
    tests = [v for k, v in sorted(globals().items()) if k.startswith("test_") and callable(v)]
    for test in tests:
        print(f"\n{test.__name__}")
        test()
    print()
    if failures:
        print(f"{len(failures)} check(s) failed")
        return 1
    print(f"All {len(tests)} APK credential inspection tests passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
