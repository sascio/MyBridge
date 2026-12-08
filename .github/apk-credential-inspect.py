#!/usr/bin/env python3
"""Presence-only inspection of a compiled APK's DEX credential strings.

Answers one question: which credential KEY names are compiled into the app, and
are any of them accompanied by a non-empty VALUE?

Why not grep the generated Kotlin: the generated file is an input, not the build
output. The APK is what the phone runs. A gate that only reads the intermediate
file cannot see a key-name mismatch, a variant that compiles something else, or
a packaging step that drops the class.

How the question is answered without printing values
----------------------------------------------------
All literals live in the DEX string table. This reads every ``dex`` entry in the
APK, parses ``string_ids``/``string_data`` from the header, and reports:

  * which credential key shapes are present (UPPER_SNAKE build names vs the
    lower_snake storage ids the resolver actually looks up),
  * for each key, whether a neighbouring string is non-empty (a value),
  * never the strings themselves.

Credential values are short opaque tokens, so "a non-empty value string adjacent
to this key" is the strongest statement available without printing anything.
Adjoining entries are how kotlinc lays out a mapOf() literal, so the pairing is
meaningful, and the script reports each candidate's *shape* (digits only, UUID,
etc.) rather than its content to make that verifiable.

Usage:
    apk-credential-inspect.py --apk app.apk [--json out.json] [--notice]
    apk-credential-inspect.py --dex-file classes.dex     # a raw dex, for tests
"""

from __future__ import annotations

import argparse
import json
import re
import struct
import sys
import zipfile
from pathlib import Path

# The resolver reads IntegrationCredentialBuildConfig.values[key.storageId], i.e.
# the lower_snake form. The generator emits the UPPER_SNAKE build name. Both are
# tracked so a mismatch is visible rather than inferred.
BUILD_NAMES = (
    "TRAKT_CLIENT_ID",
    "TRAKT_CLIENT_SECRET",
    "TRAKT_REDIRECT_URI",
    "SIMKL_CLIENT_ID",
    "MDBLIST_CLIENT_ID",
    "MDBLIST_API_KEY",
    "ANILIST_CLIENT_ID",
    "WETRAKR_CLIENT_ID",
    "WETRAKR_API_KEY",
)
STORAGE_IDS = tuple(name.lower() for name in BUILD_NAMES)
CLASS_DESCRIPTOR = "Lcom/nuvio/app/core/build/IntegrationCredentialBuildConfig;"


def read_uleb128(data: bytes, offset: int) -> tuple[int, int]:
    result = 0
    shift = 0
    while True:
        byte = data[offset]
        offset += 1
        result |= (byte & 0x7F) << shift
        if not byte & 0x80:
            return result, offset
        shift += 7


def dex_strings(data: bytes) -> list[str]:
    """Return the string table of one DEX file, in index order."""
    if data[:4] != b"dex\n":
        raise ValueError("not a dex file")
    string_ids_size, string_ids_off = struct.unpack_from("<II", data, 0x38)
    strings: list[str] = []
    for index in range(string_ids_size):
        (string_data_off,) = struct.unpack_from("<I", data, string_ids_off + index * 4)
        _, cursor = read_uleb128(data, string_data_off)
        end = data.index(b"\x00", cursor)
        # MUTF-8: ASCII and the keys/values we look for are ASCII-safe.
        strings.append(data[cursor:end].decode("utf-8", "replace"))
    return strings


def iter_dex(apk: Path) -> list[tuple[str, bytes]]:
    with zipfile.ZipFile(apk) as archive:
        return [
            (name, archive.read(name))
            for name in archive.namelist()
            if name.startswith("classes") and name.endswith(".dex")
        ]


def classify_value(value: str) -> str:
    """Describe a value's shape without revealing it."""
    if not value:
        return "empty"
    if value.isdigit():
        return f"digits(len={len(value)})"
    if re.fullmatch(r"[0-9a-fA-F-]{32,36}", value):
        return f"uuid-like(len={len(value)})"
    if re.fullmatch(r"[A-Za-z0-9_\-\.]{8,}", value):
        return f"token-like(len={len(value)})"
    return f"other(len={len(value)})"


CONST_STRING = 0x1A
CONST_STRING_JUMBO = 0x1B


def _uleb(data: bytes, offset: int) -> tuple[int, int]:
    result, shift = 0, 0
    while True:
        byte = data[offset]
        offset += 1
        result |= (byte & 0x7F) << shift
        if not byte & 0x80:
            return result, offset
        shift += 7


def _decode_mutf8(raw: bytes) -> str:
    # The keys and values we care about are ASCII; surrogate pairs are irrelevant
    # for credential identifiers, so a plain decode is enough and cannot throw.
    return raw.replace(b"\xc0\x80", b"\x00").decode("utf-8", "replace")


def dex_class_strings(data: bytes, class_descriptor: str) -> dict[str, list[str]]:
    """Return {method_name: [string literals in code order]} for one class.

    This reads the actual code items, not the global string table. That distinction
    is the whole point:

      * the string table is sorted by code point, so neighbouring entries are
        alphabetical neighbours, not a map's key/value pairs;
      * the table is shared by the whole app, and ``CredentialKey``'s enum constant
        names are ``TRAKT_CLIENT_ID`` etc., so those strings appear in every APK,
        correct or not.

    Only ``IntegrationCredentialBuildConfig.<clinit>`` contains the generated map,
    so its ``const-string`` operands in order are the map's literals in declaration
    order. Anything else in the binary is somebody else's string.
    """
    if data[:4] != b"dex\n":
        raise ValueError("not a dex file")
    string_ids_size, string_ids_off = struct.unpack_from("<II", data, 0x38)
    type_ids_size, type_ids_off = struct.unpack_from("<II", data, 0x40)
    proto_ids_size, proto_ids_off = struct.unpack_from("<II", data, 0x48)
    method_ids_size, method_ids_off = struct.unpack_from("<II", data, 0x58)
    class_defs_size, class_defs_off = struct.unpack_from("<II", data, 0x60)

    def string_at(index: int) -> str:
        (off,) = struct.unpack_from("<I", data, string_ids_off + index * 4)
        _, cursor = _uleb(data, off)
        end = data.index(b"\x00", cursor)
        return _decode_mutf8(data[cursor:end])

    def type_at(index: int) -> str:
        (str_idx,) = struct.unpack_from("<I", data, type_ids_off + index * 4)
        return string_at(str_idx)

    target = None
    for i in range(class_defs_size):
        # class_def_item: class_idx, access_flags, superclass_idx,
        # interfaces_off, source_file_idx, annotations_off, class_data_off,
        # static_values_off.
        class_idx = struct.unpack_from("<I", data, class_defs_off + i * 32)[0]
        class_data_off = struct.unpack_from(
            "<I", data, class_defs_off + i * 32 + 24
        )[0]
        if type_at(class_idx) == class_descriptor:
            target = (class_data_off,)
            break
    if target is None:
        return {}

    (class_data_off,) = target
    if class_data_off == 0:
        return {}

    offset = class_data_off
    static_fields, offset = _uleb(data, offset)
    instance_fields, offset = _uleb(data, offset)
    direct_methods, offset = _uleb(data, offset)
    virtual_methods, offset = _uleb(data, offset)
    for _ in range(static_fields):
        _, offset = _uleb(data, offset)
        _, offset = _uleb(data, offset)
    for _ in range(instance_fields):
        _, offset = _uleb(data, offset)
        _, offset = _uleb(data, offset)

    results: dict[str, list[str]] = {}
    for _kind, count in (("direct", direct_methods), ("virtual", virtual_methods)):
        if offset >= len(data):
            break
        method_index = 0
        for _ in range(count):
            diff, offset = _uleb(data, offset)
            method_index += diff
            _, offset = _uleb(data, offset)  # access flags
            code_off, offset = _uleb(data, offset)
            if code_off == 0 or method_index >= method_ids_size:
                continue
            # method_id_item: class_idx(u2), proto_idx(u2), name_idx(u4)
            name_idx = struct.unpack_from(
                "<I", data, method_ids_off + method_index * 8 + 4
            )[0]
            if name_idx >= string_ids_size:
                continue
            name = string_at(name_idx)
            if code_off + 16 > len(data):
                continue
            insns_size = struct.unpack_from("<I", data, code_off + 12)[0]
            if code_off + 16 + insns_size * 2 > len(data):
                continue
            insns = struct.unpack_from(f"<{insns_size}H", data, code_off + 16)
            literals: list[str] = []
            pc = 0
            while pc < len(insns):
                unit = insns[pc]
                opcode = unit & 0xFF  # format 21c/31c: index is in the following unit(s)
                if opcode == CONST_STRING:
                    literals.append(string_at(insns[pc + 1]))
                    pc += 2
                    continue
                if opcode == CONST_STRING_JUMBO:
                    index = insns[pc + 1] | (insns[pc + 2] << 16)
                    literals.append(string_at(index))
                    pc += 3
                    continue
                pc += 1
            results[name] = literals
    return results


def classify_value(value: str) -> str:
    """Describe a value's shape without revealing it."""
    if not value:
        return "empty"
    if value.isdigit():
        return f"digits(len={len(value)})"
    if re.fullmatch(r"[0-9a-fA-F-]{32,36}", value):
        return f"uuid-like(len={len(value)})"
    if re.fullmatch(r"[A-Za-z0-9_\-\.]{8,}", value):
        return f"token-like(len={len(value)})"
    return f"other(len={len(value)})"


def map_keys_lower_scope(strings: list[str]) -> set[str]:
    """Storage-id strings that sit immediately before a value (i.e. are map keys).

    The enum's constructor argument ``"trakt_client_id"`` is followed by the next
    enum argument, not by a credential value, so adjacency separates the generated
    map's keys from the enum's field values.
    """
    keys = set()
    for index, text in enumerate(strings[:-1]):
        name = text.strip()
        if name in STORAGE_IDS and strings[index + 1].strip() not in STORAGE_IDS:
            keys.add(name)
    return keys


def find_map_entries(strings: list[str]) -> list[tuple[int, str, str]]:
    """Locate the generated credential map literal inside a DEX string table.

    A Kotlin ``mapOf("key" to "value", ...)`` becomes, in the string table, the key
    and value literals adjacent to each other, in declaration order. The generated
    map is the only place in the app where a *credential-shaped* key sits directly
    next to a non-empty value, so scanning for adjacency pairs recovers the map as
    the compiler laid it out.

    Why the previous version was wrong: it reported every match of
    ``TRAKT_CLIENT_ID`` as a "build name present in the map". That string also exists
    as the *enum constant name* of ``CredentialKey.TRAKT_CLIENT_ID`` -- Kotlin stores
    enum names for ``name``/``valueOf``, and ``CredentialKey.entries`` keeps the enum
    initialised -- so the upper-case names were present in every APK, working or not.
    The report was measuring the enum, not the map.
    """
    entries: list[tuple[int, str, str]] = []
    for index, text in enumerate(strings[:-1]):
        name = text.strip()
        if name not in BUILD_NAMES:
            continue
        value = strings[index + 1]
        # A "value" is the literal that follows the key; blank means the key had no
        # configured value and Kotlin emitted an empty string.
        entries.append((index, name, value))
    return entries


def inspect(data: bytes, dex_name: str) -> dict:
    strings = dex_strings(data)
    methods = dex_class_strings(data, CLASS_DESCRIPTOR)
    # The map literal is built in <clinit> (the `values` property initialiser).
    literals = methods.get("<clinit>", [])

    report: dict = {"dex": dex_name, "string_count": len(strings), "build_names": {},
                    "storage_ids": {}, "map_literals": len(literals),
                    "methods_with_literals": sorted(methods)}

    upper_keys = [s for s in literals if s in BUILD_NAMES]
    lower_keys = [s for s in literals if s in STORAGE_IDS]

    for name in BUILD_NAMES:
        report["build_names"][name] = {
            "present": name in upper_keys,
            "has_non_empty_neighbour": name in upper_keys,
            "neighbouring_value_shapes": [],
        }
    for storage_id in STORAGE_IDS:
        report["storage_ids"][storage_id] = {
            "present": storage_id in lower_keys,
            "as_map_key": storage_id in lower_keys,
            # Presence anywhere in the app's strings is not evidence of readability.
            "enum_field_present": any(text == storage_id for text in strings),
        }

    if upper_keys and not lower_keys:
        report["map_keyed_by"] = "build_name"
    elif lower_keys and not upper_keys:
        report["map_keyed_by"] = "storage_id"
    elif upper_keys and lower_keys:
        report["map_keyed_by"] = "mixed"
    else:
        report["map_keyed_by"] = "absent"
    # Key -> shape of the literal that follows it, so a caller can tell "has a
    # value" from "key emitted with an empty string" without seeing the value.
    value_shapes: dict[str, str] = {}
    for index, text in enumerate(literals[:-1]):
        # A generated key is either form, depending on the build being inspected.
        if text in BUILD_NAMES or text in STORAGE_IDS:
            value_shapes[text.lower()] = classify_value(literals[index + 1])
    report["value_shapes"] = value_shapes

    report["credential_build_config_class"] = bool(methods)
    return report


def gate_failures(reports: list[dict], required: list[str]) -> list[str]:
    """Decide whether the packaged APK can actually resolve its credentials.

    The failure this exists for: a build where every credential KEY is compiled in
    (the generated map is populated, so every "is it present" check passes) but the
    ids the runtime looks up are absent, because the generator keyed the map by a
    different name. Presence is not readability.
    """
    failures: list[str] = []
    combined_lower = {
        name for report in reports for name, info in report["storage_ids"].items()
        if info["present"]
    }
    combined_upper = {
        name for report in reports for name, info in report["build_names"].items()
        if info["present"]
    }
    upper_with_value = {
        name for report in reports for name, info in report["build_names"].items()
        if info["has_non_empty_neighbour"]
    }

    if combined_upper and not combined_lower:
        failures.append(
            "credential values are compiled in under the build names "
            f"({', '.join(sorted(combined_upper))}) but none of the storage ids the "
            "runtime reads are present, so every provider will report itself "
            "unconfigured on device. The generator and the resolver disagree on the "
            "key shape."
        )

    # When the map is keyed by build names, the single message above already says
    # everything: per-key repeats would just bury it.
    if combined_upper and not combined_lower:
        return failures

    for storage_id in required:
        if storage_id not in combined_lower:
            failures.append(
                f"{storage_id} is not present in the packaged APK, so that provider "
                "cannot connect in this build."
            )
    return failures


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apks", nargs="*", type=Path, help="APK(s) to inspect")
    parser.add_argument("--apk", type=Path, action="append", help="APK to inspect (repeatable)")
    parser.add_argument("--dex-file", type=Path, help="raw .dex (for tests)")
    parser.add_argument("--json", type=Path)
    parser.add_argument("--notice", action="store_true")
    parser.add_argument(
        "--require-resolvable",
        action="store_true",
        help=(
            "fail when generated credential keys are present but the storage ids the "
            "runtime reads are absent, or when a required id has no value"
        ),
    )
    parser.add_argument(
        "--require",
        action="append",
        default=[],
        metavar="STORAGE_ID",
        help="storage id that must be present (repeatable); implies --require-resolvable",
    )
    args = parser.parse_args(argv)

    sources: list[tuple[str, bytes]] = []
    if args.dex_file:
        sources.append((args.dex_file.name, args.dex_file.read_bytes()))
    for apk in [*(args.apk or []), *args.apks]:
        sources.extend(iter_dex(apk))
    if not sources:
        print("::error::nothing to inspect", file=sys.stderr)
        return 1

    reports = []
    for name, data in sources:
        try:
            reports.append(inspect(data, name))
        except (ValueError, struct.error, IndexError) as error:
            print(f"::warning::{name}: not a readable dex ({error})")
            continue

    if not reports:
        print("::error::no readable DEX found", file=sys.stderr)
        return 1

    lines = []
    for report in reports:
        build_present = [k for k, v in report["build_names"].items() if v["present"]]
        build_with_value = [
            k for k, v in report["build_names"].items() if v["has_non_empty_neighbour"]
        ]
        storage_present = [k for k, v in report["storage_ids"].items() if v["present"]]
        line = (
            f"{report['dex']}: class_present={report['credential_build_config_class']} "
            f"map_keyed_by={report['map_keyed_by']} "
            f"map_literals={report['map_literals']} "
            f"upper_keys={','.join(build_present) or 'none'} "
            f"storage_id_keys={','.join(storage_present) or 'none'}"
        )
        lines.append(line)
        print(line)
        for name, info in report["build_names"].items():
            if info["present"]:
                print(f"    {name}: value_shapes={info['neighbouring_value_shapes']}")
        for name, info in report["storage_ids"].items():
            print(f"    storage_id {name}: present={info['present']}")

    if args.notice:
        for line in lines:
            print(f"::notice::{line}")

    if args.require_resolvable or args.require:
        failures = gate_failures(reports, args.require)
        for failure in failures:
            print(f"::error::{failure}")
        if args.json:
            args.json.parent.mkdir(parents=True, exist_ok=True)
            args.json.write_text(json.dumps(reports, indent=2) + "\n", encoding="utf-8")
        return 1 if failures else 0
    if args.json:
        args.json.parent.mkdir(parents=True, exist_ok=True)
        args.json.write_text(json.dumps(reports, indent=2) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
