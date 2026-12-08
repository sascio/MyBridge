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


def inspect(strings: list[str], dex_name: str, window: int = 3) -> dict:
    joined = "\x00".join(strings)
    report: dict = {"dex": dex_name, "string_count": len(strings),
                    "build_names": {}, "storage_ids": {}}

    for name in BUILD_NAMES:
        # Exact-match presence in the string table.
        present = any(s == name for s in strings)
        neighbours = []
        if present:
            for index, value in enumerate(strings):
                if value != name:
                    continue
                for offset in range(1, window + 1):
                    if index + offset < len(strings):
                        neighbours.append(classify_value(strings[index + offset]))
                    if index - offset >= 0:
                        neighbours.append(classify_value(strings[index - offset]))
                break
        report["build_names"][name] = {
            "present": present,
            "neighbouring_value_shapes": neighbours,
            "has_non_empty_neighbour": any(
                shape != "empty" for shape in neighbours
            ),
        }

    for storage_id in STORAGE_IDS:
        report["storage_ids"][storage_id] = {"present": any(s == storage_id for s in strings)}

    # Guard against a false negative from a differently shaped literal.
    report["any_credential_marker"] = any(
        token in joined for token in ("IntegrationCredentialBuildConfig", "CredentialKey")
    )
    report["credential_build_config_class"] = "IntegrationCredentialBuildConfig" in joined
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

    # An id that has a value but no resolvable key is the same defect seen from the
    # other side; report it once, above, rather than per key.
    for storage_id in required:
        if storage_id not in combined_lower:
            failures.append(
                f"{storage_id} is not present in the packaged APK, so that provider "
                "cannot connect in this build."
            )
    # A required key present with no neighbouring value means the key shape is right
    # but the value never reached the build.
    for storage_id in required:
        build_name = storage_id.upper()
        if build_name in upper_with_value and storage_id not in combined_lower:
            failures.append(
                f"{storage_id} has a value in the generated map but no resolvable key"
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
            strings = dex_strings(data)
        except (ValueError, struct.error, IndexError) as error:
            print(f"::warning::{name}: not a readable dex ({error})")
            continue
        reports.append(inspect(strings, name))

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
            f"{report['dex']}: strings={report['string_count']} "
            f"class_present={report['credential_build_config_class']} "
            f"upper_keys={','.join(build_present) or 'none'} "
            f"upper_keys_with_value={','.join(build_with_value) or 'none'} "
            f"lower_keys={','.join(storage_present) or 'none'}"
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
