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


def build_dex(clinit_literals, include_enum=True):
    """A DEX with a real IntegrationCredentialBuildConfig whose <clinit> holds literals.

    Also emits a CredentialKey-like enum class whose constant names and storageId
    arguments are in the global string table -- exactly as the real app has them --
    so a test can prove those strings are NOT mistaken for the map's keys.
    """
    ENUM_DESCRIPTOR = "Lcom/nuvio/app/core/credentials/CredentialKey;"
    CONFIG_DESCRIPTOR = "Lcom/nuvio/app/core/build/IntegrationCredentialBuildConfig;"

    type_names = [CONFIG_DESCRIPTOR] + ([ENUM_DESCRIPTOR] if include_enum else [])
    method_names = [("<clinit>", CONFIG_DESCRIPTOR, "V"), ("<init>", CONFIG_DESCRIPTOR, "V")]

    # Literals: the enum's names/ids first (they exist in every build), then the map.
    literals = []
    if include_enum:
        literals += [n for n in STORAGE_ID_FIELD_VALUES]
        literals += [n.upper() for n in STORAGE_ID_FIELD_VALUES]
    literals += list(clinit_literals)

    all_strings = sorted(set(
        type_names + [n for n, _, _ in method_names] + ["V", "I"]
        + literals + [CONFIG_DESCRIPTOR, ENUM_DESCRIPTOR]
    ), key=lambda t: t.encode("utf-8"))

    index_of = {t: i for i, t in enumerate(all_strings)}
    header_size = 0x70
    n_str = len(all_strings)
    n_type = len(type_names)
    n_proto = 1
    n_method = len(method_names)

    string_ids_off = header_size
    type_ids_off = string_ids_off + n_str * 4
    proto_ids_off = type_ids_off + n_type * 4
    method_ids_off = proto_ids_off + n_proto * 12
    class_defs_off = method_ids_off + n_method * 8
    data_off = class_defs_off + len(type_names) * 32

    data = bytearray()
    string_offsets = []
    for text in all_strings:
        encoded = text.encode("utf-8")
        string_offsets.append(data_off + len(data))
        data += uleb128(len(encoded)) + encoded + b"\x00"
    while (data_off + len(data)) % 4:
        data += b"\x00"

    def code_item(insns):
        # registers=0, ins=0, outs=0, tries=0, debug=0, insns_size, insns
        body = struct.pack("<HHHHII", 0, 0, 0, 0, 0, len(insns))
        body += struct.pack(f"<{len(insns)}H", *insns)
        return body

    # <clinit>: const-string v0, <literal> for each literal; return-void.
    clinit = []
    for text in clinit_literals:
        clinit.append(0x001A)                      # const-string v0, string@idx (high byte = reg)
        clinit.append(index_of[text] & 0xFFFF)
    clinit.append(0x000E)                          # return-void

    # <init>: just return-void
    init_insns = [0x000E]

    code_clinit_off = data_off + len(data)
    data += code_item(clinit)
    code_init_off = data_off + len(data)
    data += code_item(init_insns)

    class_data_off = data_off + len(data)
    # static_fields=0, instance_fields=0, direct_methods=2, virtual=0
    class_data = uleb128(0) + uleb128(0) + uleb128(2) + uleb128(0)
    class_data += uleb128(0) + uleb128(1) + uleb128(code_clinit_off)   # method 0 = <clinit>
    class_data += uleb128(1) + uleb128(1) + uleb128(code_init_off)     # method 1 = <init>
    data += class_data

    string_ids = b"".join(struct.pack("<I", o) for o in string_offsets)
    type_ids = b"".join(struct.pack("<I", index_of[t]) for t in type_names)
    proto_ids = struct.pack("<III", index_of["V"], 0, 0)   # return type V, no params
    # method_id_item: class_idx(u2), proto_idx(u2), name_idx(u4)
    method_ids = b"".join(
        struct.pack("<HHI", type_names.index(CONFIG_DESCRIPTOR), 0, index_of[method_name])
        for method_name, _, _ in method_names
    )

    def class_def(desc):
        # class_idx is a type_id index, not a string index.
        return struct.pack("<IIIIIIII", type_names.index(desc), 1, 0xFFFFFFFF, 0,
                           0xFFFFFFFF, 0,
                           class_data_off if desc == CONFIG_DESCRIPTOR else 0,
                           0xFFFFFFFF)

    class_defs = b"".join(class_def(d) for d in type_names)

    header = bytearray(header_size)
    header[0:8] = b"dex\n035\x00"
    struct.pack_into("<II", header, 0x34, len(data), data_off)  # data_size, data_off
    struct.pack_into("<II", header, 0x38, n_str, string_ids_off)
    struct.pack_into("<II", header, 0x40, n_type, type_ids_off)
    struct.pack_into("<II", header, 0x48, n_proto, proto_ids_off)
    struct.pack_into("<II", header, 0x50, 0, 0)
    struct.pack_into("<II", header, 0x58, n_method, method_ids_off)
    struct.pack_into("<II", header, 0x60, len(type_names), class_defs_off)
    struct.pack_into("<II", header, 0x68, len(data), data_off)

    return (bytes(header) + string_ids + type_ids + proto_ids + method_ids
            + class_defs + bytes(data))


def run_inspector(dex_path, *extra):
    out = dex_path.parent / "out.json"
    result = subprocess.run(
        [sys.executable, str(SCRIPT), "--dex-file", str(dex_path), "--json", str(out), *extra],
        capture_output=True, text=True, check=False,
    )
    report = json.loads(out.read_text()) if out.is_file() else []
    return result, report


# The enum's storageId constructor arguments and constant names exist in EVERY
# build, correct or not: Kotlin stores enum names for name()/valueOf(), and the
# storageId strings are constructor arguments. A test that omits them proves nothing.
STORAGE_ID_FIELD_VALUES = [
    "trakt_client_id", "trakt_client_secret", "trakt_redirect_uri",
    "simkl_client_id", "mdblist_client_id", "mdblist_api_key",
    "anilist_client_id", "wetrakr_client_id", "wetrakr_api_key",
]

# 0.1.22: <clinit> builds mapOf("TRAKT_CLIENT_ID" to "<value>", ...). Values ARE
# present and the keys are strings; the resolver just looks up a different key.
BROKEN_MAP_LITERALS = [
    "TRAKT_CLIENT_ID", "synth-trakt-value-111",
    "TRAKT_CLIENT_SECRET", "",
    "SIMKL_CLIENT_ID", "synth-simkl-value-222",
    "MDBLIST_CLIENT_ID", "synth-mdblist-value-333",
]

# Fixed: <clinit> builds mapOf("trakt_client_id" to "<value>", ...).
WORKING_MAP_LITERALS = []
for _name in STORAGE_ID_FIELD_VALUES:
    WORKING_MAP_LITERALS += [_name, "" if _name == "trakt_client_secret" else f"synth-{_name}"]

def build_dex(clinit_literals, include_enum=True):
    """A DEX with a real IntegrationCredentialBuildConfig whose <clinit> holds literals.

    Also emits a CredentialKey-like enum class whose constant names and storageId
    arguments are in the global string table -- exactly as the real app has them --
    so a test can prove those strings are NOT mistaken for the map's keys.
    """
    ENUM_DESCRIPTOR = "Lcom/nuvio/app/core/credentials/CredentialKey;"
    CONFIG_DESCRIPTOR = "Lcom/nuvio/app/core/build/IntegrationCredentialBuildConfig;"

    type_names = [CONFIG_DESCRIPTOR] + ([ENUM_DESCRIPTOR] if include_enum else [])
    method_names = [("<clinit>", CONFIG_DESCRIPTOR, "V"), ("<init>", CONFIG_DESCRIPTOR, "V")]

    # Literals: the enum's names/ids first (they exist in every build), then the map.
    literals = []
    if include_enum:
        literals += [n for n in STORAGE_ID_FIELD_VALUES]
        literals += [n.upper() for n in STORAGE_ID_FIELD_VALUES]
    literals += list(clinit_literals)

    all_strings = sorted(set(
        type_names + [n for n, _, _ in method_names] + ["V", "I"]
        + literals + [CONFIG_DESCRIPTOR, ENUM_DESCRIPTOR]
    ), key=lambda t: t.encode("utf-8"))

    index_of = {t: i for i, t in enumerate(all_strings)}
    header_size = 0x70
    n_str = len(all_strings)
    n_type = len(type_names)
    n_proto = 1
    n_method = len(method_names)

    string_ids_off = header_size
    type_ids_off = string_ids_off + n_str * 4
    proto_ids_off = type_ids_off + n_type * 4
    method_ids_off = proto_ids_off + n_proto * 12
    class_defs_off = method_ids_off + n_method * 8
    data_off = class_defs_off + len(type_names) * 32

    data = bytearray()
    string_offsets = []
    for text in all_strings:
        encoded = text.encode("utf-8")
        string_offsets.append(data_off + len(data))
        data += uleb128(len(encoded)) + encoded + b"\x00"
    while (data_off + len(data)) % 4:
        data += b"\x00"

    def code_item(insns):
        # registers=0, ins=0, outs=0, tries=0, debug=0, insns_size, insns
        body = struct.pack("<HHHHII", 0, 0, 0, 0, 0, len(insns))
        body += struct.pack(f"<{len(insns)}H", *insns)
        return body

    # <clinit>: const-string v0, <literal> for each literal; return-void.
    clinit = []
    for text in clinit_literals:
        clinit.append(0x001A)                      # const-string v0, string@idx (high byte = reg)
        clinit.append(index_of[text] & 0xFFFF)
    clinit.append(0x000E)                          # return-void

    # <init>: just return-void
    init_insns = [0x000E]

    code_clinit_off = data_off + len(data)
    data += code_item(clinit)
    code_init_off = data_off + len(data)
    data += code_item(init_insns)

    class_data_off = data_off + len(data)
    # static_fields=0, instance_fields=0, direct_methods=2, virtual=0
    class_data = uleb128(0) + uleb128(0) + uleb128(2) + uleb128(0)
    class_data += uleb128(0) + uleb128(1) + uleb128(code_clinit_off)   # method 0 = <clinit>
    class_data += uleb128(1) + uleb128(1) + uleb128(code_init_off)     # method 1 = <init>
    data += class_data

    string_ids = b"".join(struct.pack("<I", o) for o in string_offsets)
    type_ids = b"".join(struct.pack("<I", index_of[t]) for t in type_names)
    proto_ids = struct.pack("<III", index_of["V"], 0, 0)   # return type V, no params
    # method_id_item: class_idx(u2), proto_idx(u2), name_idx(u4)
    method_ids = b"".join(
        struct.pack("<HHI", type_names.index(CONFIG_DESCRIPTOR), 0, index_of[method_name])
        for method_name, _, _ in method_names
    )

    def class_def(desc):
        # class_idx is a type_id index, not a string index.
        return struct.pack("<IIIIIIII", type_names.index(desc), 1, 0xFFFFFFFF, 0,
                           0xFFFFFFFF, 0,
                           class_data_off if desc == CONFIG_DESCRIPTOR else 0,
                           0xFFFFFFFF)

    class_defs = b"".join(class_def(d) for d in type_names)

    header = bytearray(header_size)
    header[0:8] = b"dex\n035\x00"
    struct.pack_into("<II", header, 0x34, len(data), data_off)  # data_size, data_off
    struct.pack_into("<II", header, 0x38, n_str, string_ids_off)
    struct.pack_into("<II", header, 0x40, n_type, type_ids_off)
    struct.pack_into("<II", header, 0x48, n_proto, proto_ids_off)
    struct.pack_into("<II", header, 0x50, 0, 0)
    struct.pack_into("<II", header, 0x58, n_method, method_ids_off)
    struct.pack_into("<II", header, 0x60, len(type_names), class_defs_off)
    struct.pack_into("<II", header, 0x68, len(data), data_off)

    return (bytes(header) + string_ids + type_ids + proto_ids + method_ids
            + class_defs + bytes(data))


def run_inspector(dex_path, *extra):
    out = dex_path.parent / "out.json"
    result = subprocess.run(
        [sys.executable, str(SCRIPT), "--dex-file", str(dex_path), "--json", str(out), *extra],
        capture_output=True, text=True, check=False,
    )
    report = json.loads(out.read_text()) if out.is_file() else []
    return result, report


# Kotlin stores every enum constant's name, and CredentialKey declares these exact
# identifiers. They are present in EVERY build, working or broken -- which is why an
# inspector that only looks for these strings cannot tell the two apart.
ENUM_CONSTANT_NAMES = [
    "TRAKT_CLIENT_ID", "TRAKT_CLIENT_SECRET", "TRAKT_REDIRECT_URI",
    "SIMKL_CLIENT_ID", "MDBLIST_CLIENT_ID", "MDBLIST_API_KEY",
    "ANILIST_CLIENT_ID", "WETRAKR_CLIENT_ID", "WETRAKR_API_KEY",
]

# The enum's storageId arguments, also always present.
STORAGE_ID_FIELD_VALUES = [
    "trakt_client_id", "trakt_client_secret", "trakt_redirect_uri",
    "simkl_client_id", "mdblist_client_id", "mdblist_api_key",
    "anilist_client_id", "wetrakr_client_id", "wetrakr_api_key",
]

# 0.1.22: the generated map keyed by build names. Keys sit beside their values.
BROKEN_STRINGS = [
    "Lcom/nuvio/app/core/build/IntegrationCredentialBuildConfig;",
    *ENUM_CONSTANT_NAMES,
    *STORAGE_ID_FIELD_VALUES,
    # The map itself, keyed by build names, values beside them. No storage-id key
    # is emitted by the generator, so the resolver can never find these.
    "TRAKT_CLIENT_ID", "synth-trakt-value-111",
    "SIMKL_CLIENT_ID", "synth-simkl-value-222",
    "MDBLIST_CLIENT_ID", "synth-mdblist-value-333",
]

# Fixed: the generated map keyed by storage ids.
WORKING_STRINGS = [
    "Lcom/nuvio/app/core/build/IntegrationCredentialBuildConfig;",
    *ENUM_CONSTANT_NAMES,
    *STORAGE_ID_FIELD_VALUES,
    "trakt_client_id", "synth-trakt-value-111",
]


def test_broken_build_is_visible():
    with tempfile.TemporaryDirectory() as tmp:
        dex = Path(tmp) / "classes.dex"
        dex.write_bytes(build_dex(BROKEN_MAP_LITERALS))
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
        dex.write_bytes(build_dex(WORKING_MAP_LITERALS))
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
        dex.write_bytes(build_dex(BROKEN_MAP_LITERALS))
        result, report = run_inspector(dex)
        for secret in ("synth-trakt-value-111", "synth-simkl-value-222",
                       "synth-mdblist-value-333"):
            check(f"{secret} not printed", secret not in result.stdout)
        check("shape is reported instead",
              "digits(" in result.stdout or "token-like(" in result.stdout
              or "value_shapes=" in result.stdout, result.stdout)


def test_empty_value_is_distinguishable_from_present():
    """A key with an empty literal must not look like a configured value."""
    with tempfile.TemporaryDirectory() as tmp:
        dex = Path(tmp) / "classes.dex"
        dex.write_bytes(build_dex(WORKING_MAP_LITERALS))
        _, report = run_inspector(dex)
        entry = report[0]
        # trakt_client_id is followed by a value; trakt_client_secret by "".
        check("the map is keyed by storage id",
              entry["map_keyed_by"] == "storage_id", entry["map_keyed_by"])
        shapes = entry["value_shapes"]
        check("the empty literal is visible as empty",
              shapes.get("trakt_client_secret") == "empty", shapes)
        check("the populated literal is not empty",
              shapes.get("trakt_client_id", "empty") != "empty", shapes)


def test_the_gate_fails_a_build_whose_map_is_unreadable():
    """The exact 0.1.22 shape: keys present, runtime ids absent, hashed values present."""
    with tempfile.TemporaryDirectory() as tmp:
        dex = Path(tmp) / "classes.dex"
        dex.write_bytes(build_dex(BROKEN_MAP_LITERALS))
        result, _ = run_inspector(dex, "--require-resolvable")
        check("the unreadable map fails the gate", result.returncode == 1, result.stdout)
        check("the failure explains the key-shape mismatch",
              "key shape" in result.stdout, result.stdout)


def test_the_gate_passes_a_build_whose_map_is_readable():
    with tempfile.TemporaryDirectory() as tmp:
        dex = Path(tmp) / "classes.dex"
        dex.write_bytes(build_dex(WORKING_MAP_LITERALS))
        result, _ = run_inspector(dex, "--require-resolvable")
        check("a readable map passes the gate", result.returncode == 0, result.stdout)


def test_a_merged_clinit_still_yields_only_the_map():
    """R8 merges classes, so one method can hold the map AND the enum's names.

    The real release APK hit exactly this: 40 literals in one <clinit>, both key
    forms present, and a naive whole-method view called it a broken mixture in a
    correctly generated build.
    """
    with tempfile.TemporaryDirectory() as tmp:
        dex = Path(tmp) / "classes.dex"
        merged = (
            [n.upper() for n in STORAGE_ID_FIELD_VALUES]   # enum constant names
            + ["synthetic unrelated literal"]
            + WORKING_MAP_LITERALS                          # the generated map
            + STORAGE_ID_FIELD_VALUES                       # enum constructor args
        )
        dex.write_bytes(build_dex(merged))
        result, report = run_inspector(dex, "--require-resolvable",
                                       "--require", "trakt_client_id")
        entry = report[0]
        check("the map run is isolated from the enum names",
              entry["map_keyed_by"] == "storage_id", entry["map_keyed_by"])
        check("only the map's own literals are counted",
              entry["map_literals"] == len(WORKING_MAP_LITERALS), entry["map_literals"])
        check("a merged class does not fail the gate", result.returncode == 0, result.stdout)


def test_keys_need_not_be_adjacent_in_the_method():
    """The real release method interleaves keys at positions 0,1,5,6,9,10,...

    R8 reorders literals, so the map's keys are not contiguous. Extraction must
    find all nine anyway -- a strict key/value alternation recovered only seven,
    which is exactly how this failed on a correct build.
    """
    with tempfile.TemporaryDirectory() as tmp:
        dex = Path(tmp) / "classes.dex"
        interleaved: list[str] = []
        for index, name in enumerate(STORAGE_ID_FIELD_VALUES):
            interleaved.append(name)
            interleaved.append("" if name == "trakt_client_secret" else f"synth-{name}")
            if index % 2 == 0:
                interleaved.append("unrelated-constant")
        dex.write_bytes(build_dex(interleaved))
        result, report = run_inspector(dex, "--require-resolvable")
        entry = report[0]
        check("all nine keys are recovered",
              len(entry["storage_ids"]) == 9
              and all(info["present"] for info in entry["storage_ids"].values()),
              entry["storage_ids"])
        check("interleaved constants do not fail the gate", result.returncode == 0, result.stdout)


def test_the_gate_requires_the_ids_the_providers_need():
    with tempfile.TemporaryDirectory() as tmp:
        dex = Path(tmp) / "classes.dex"
        dex.write_bytes(build_dex(WORKING_MAP_LITERALS))
        ok, _ = run_inspector(dex, "--require", "trakt_client_id", "--require", "simkl_client_id")
        check("present required ids pass", ok.returncode == 0, ok.stdout)
        # An id the build does not carry at all must still be named and fail.
        absent, _ = run_inspector(dex, "--require", "not_a_credential_id")
        check("an absent required id fails", absent.returncode == 1, absent.stdout)
        check("the absent id is named", "not_a_credential_id" in absent.stdout)


def test_the_gate_does_not_print_values():
    with tempfile.TemporaryDirectory() as tmp:
        dex = Path(tmp) / "classes.dex"
        dex.write_bytes(build_dex(BROKEN_MAP_LITERALS))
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
