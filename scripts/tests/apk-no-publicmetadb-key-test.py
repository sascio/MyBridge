#!/usr/bin/env python3
"""Prove the PublicMetaDB APK check can tell a leaking build from a clean one.

The check exists because PublicMetaDB is absent from the build-time credential
map by design -- its key is typed by the user at runtime -- so
`apk-credential-inspect.py` says nothing about it. These fixtures are synthetic
DEX string tables:

  * CLEAN  -- persistence ids and the public URL, no candidate key.
  * KEYED  -- the same, plus an opaque token shaped like an API key. This is the
              build that must fail.
  * NOSTORE -- no persistence ids. A build that dropped storage would forget
              every saved key, so this must fail too.

No real key appears here; the synthetic token is obviously fake and only its
shape matters.
"""

import struct
import subprocess
import sys
import tempfile
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
SCRIPT = REPO / ".github/apk-no-publicmetadb-key.py"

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
    """A minimal readable DEX: header + string_ids + string_data only.

    `dex_strings` reads the string table, so no class definitions are needed to
    exercise the check. Sorted by UTF-8 bytes, as the format requires.
    """
    unique = sorted(set(strings), key=lambda t: t.encode("utf-8"))
    header_size = 0x70
    n_str = len(unique)
    string_ids_off = header_size
    data_off = string_ids_off + n_str * 4

    data = bytearray()
    offsets = []
    for text in unique:
        encoded = text.encode("utf-8")
        offsets.append(data_off + len(data))
        data += uleb128(len(encoded)) + encoded + b"\x00"
    while (data_off + len(data)) % 4:
        data += b"\x00"

    header = bytearray(b"\x00" * header_size)
    header[0:8] = b"dex\n035\x00"
    struct.pack_into("<I", header, 0x20, header_size)   # header_size
    struct.pack_into("<I", header, 0x24, 0x12345678)    # endian_tag
    struct.pack_into("<I", header, 0x38, n_str)         # string_ids_size
    struct.pack_into("<I", header, 0x3C, string_ids_off)  # string_ids_off
    struct.pack_into("<I", header, 0x40, data_off)      # data_size

    string_ids = b"".join(struct.pack("<I", o) for o in offsets)
    return bytes(header) + string_ids + bytes(data)


PERSISTENCE = [
    "nuvio_publicmetadb_auth",
    "com.nuvio.media.publicmetadb.credentials.v1",
    "https://publicmetadb.com",
]

CLEAN = PERSISTENCE + [
    "Bearer ",
    "RATE_LIMITED",
    "Authorization",
    "PublicMetaDbApiClient",
    "settings_publicmetadb_connected_as",
]

# Shape only: 24+ chars, letters AND digits. Not a real credential.
FAKE_KEY = "pmdbfake0000000000000000abcd"

LEAKING = CLEAN + [FAKE_KEY]


def run(strings, label):
    with tempfile.TemporaryDirectory() as tmp:
        dex = Path(tmp) / f"{label}.dex"
        dex.write_bytes(build_dex(strings))
        return subprocess.run(
            [sys.executable, str(SCRIPT), "--dex-file", str(dex)],
            capture_output=True,
            text=True,
        )


def main():
    print("== a clean APK passes, and reports what it found")
    result = run(CLEAN, "clean")
    check("clean build exits 0", result.returncode == 0, result.stdout + result.stderr)
    check(
        "clean build confirms persistence ids",
        "persistence_ids=yes" in result.stdout,
        result.stdout,
    )
    check("clean build finds no candidate", "key_candidates=0" in result.stdout, result.stdout)

    print("== a build carrying a key-shaped literal fails")
    result = run(LEAKING, "leaking")
    check("leaking build exits 1", result.returncode == 1, result.stdout + result.stderr)
    check(
        "leaking build names the problem",
        "possible embedded API key" in result.stdout,
        result.stdout,
    )
    check(
        "leaking build reports the count",
        "key_candidates=1" in result.stdout,
        result.stdout,
    )

    print("== the failure never prints the value")
    check(
        "the token itself is not echoed",
        FAKE_KEY not in result.stdout and FAKE_KEY not in result.stderr,
        "the check must report a masked shape, never the string",
    )
    check(
        "but its shape is reported",
        "len=" in result.stdout and "first=" in result.stdout,
        result.stdout,
    )

    print("== a build that dropped persistence fails")
    result = run([s for s in CLEAN if s not in PERSISTENCE], "nostore")
    check("build without storage exits 1", result.returncode == 1, result.stdout + result.stderr)
    check(
        "the missing identity is named",
        "missing persistence identity" in result.stdout,
        result.stdout,
    )

    print("== the allow-list keeps ordinary identifiers from matching")
    result = run(CLEAN, "clean-again")
    check(
        "Authorization / RATE_LIMITED are not candidates",
        "key_candidates=0" in result.stdout,
        result.stdout,
    )

    if failures:
        print(f"\n{len(failures)} check(s) failed")
        return 1
    print("\nall PublicMetaDB APK checks passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
