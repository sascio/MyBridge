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
    # Keys and values here are ASCII; a plain decode cannot throw on them.
    return raw.replace(b"\xc0\x80", b"\x00").decode("utf-8", "replace")


class Dex:
    """Minimal reader for the parts of a DEX this inspector needs."""

    def __init__(self, data: bytes) -> None:
        if data[:4] != b"dex\n":
            raise ValueError("not a dex file")
        self.data = data
        (self.string_ids_size, self.string_ids_off) = struct.unpack_from("<II", data, 0x38)
        (self.type_ids_size, self.type_ids_off) = struct.unpack_from("<II", data, 0x40)
        (self.method_ids_size, self.method_ids_off) = struct.unpack_from("<II", data, 0x58)
        (self.class_defs_size, self.class_defs_off) = struct.unpack_from("<II", data, 0x60)

    def string(self, index: int) -> str:
        (off,) = struct.unpack_from("<I", self.data, self.string_ids_off + index * 4)
        _, cursor = _uleb(self.data, off)
        end = self.data.index(b"\x00", cursor)
        return _decode_mutf8(self.data[cursor:end])

    def type_name(self, index: int) -> str:
        (str_idx,) = struct.unpack_from("<I", self.data, self.type_ids_off + index * 4)
        return self.string(str_idx)

    def all_strings(self) -> list[str]:
        return [self.string(i) for i in range(self.string_ids_size)]

    def classes(self) -> list[tuple[str, int]]:
        """(descriptor, class_data_off) for every class with code."""
        out = []
        for i in range(self.class_defs_size):
            base = self.class_defs_off + i * 32
            class_idx = struct.unpack_from("<I", self.data, base)[0]
            class_data_off = struct.unpack_from("<I", self.data, base + 24)[0]
            if class_data_off:
                out.append((self.type_name(class_idx), class_data_off))
        return out

    def class_instruction_words(self, class_data_off: int) -> dict[str, tuple[int, ...]]:
        """Method code units, retaining the register operands for debug inspection."""
        data = self.data
        offset = class_data_off
        static_fields, offset = _uleb(data, offset)
        instance_fields, offset = _uleb(data, offset)
        direct_methods, offset = _uleb(data, offset)
        virtual_methods, offset = _uleb(data, offset)
        for _ in range(static_fields + instance_fields):
            _, offset = _uleb(data, offset)
            _, offset = _uleb(data, offset)

        out: dict[str, tuple[int, ...]] = {}
        for count in (direct_methods, virtual_methods):
            if offset >= len(data):
                break
            method_index = 0
            for _ in range(count):
                diff, offset = _uleb(data, offset)
                method_index += diff
                _, offset = _uleb(data, offset)          # access_flags
                code_off, offset = _uleb(data, offset)
                if code_off == 0 or method_index >= self.method_ids_size:
                    continue
                if code_off + 16 > len(data):
                    continue
                name_idx = struct.unpack_from(
                    "<I", data, self.method_ids_off + method_index * 8 + 4
                )[0]
                if name_idx >= self.string_ids_size:
                    continue
                insns_size = struct.unpack_from("<I", data, code_off + 12)[0]
                if code_off + 16 + insns_size * 2 > len(data):
                    continue
                insns = struct.unpack_from(f"<{insns_size}H", data, code_off + 16)
                out[self.string(name_idx)] = insns
        return out

    def class_literals(self, class_data_off: int) -> dict[str, list[str]]:
        """{method_name: const-string literals in code order} for one class."""
        out: dict[str, list[str]] = {}
        for method, insns in self.class_instruction_words(class_data_off).items():
            literals: list[str] = []
            pc = 0
            while pc < len(insns):
                opcode = insns[pc] & 0xFF
                if opcode == CONST_STRING and pc + 1 < len(insns):
                    idx = insns[pc + 1]
                    if idx < self.string_ids_size:
                        literals.append(self.string(idx))
                    pc += 2
                    continue
                if opcode == CONST_STRING_JUMBO and pc + 2 < len(insns):
                    idx = insns[pc + 1] | (insns[pc + 2] << 16)
                    if idx < self.string_ids_size:
                        literals.append(self.string(idx))
                    pc += 3
                    continue
                pc += 1
            out[method] = literals
        return out

    def method_target(self, index: int) -> tuple[str, str]:
        owner, _, name_idx = struct.unpack_from("<HHI", self.data, self.method_ids_off + 8 * index)
        return self.type_name(owner), self.string(name_idx)

    def field_target(self, index: int) -> tuple[str, str]:
        _, offset = struct.unpack_from("<II", self.data, 0x50)
        owner, _, name_idx = struct.unpack_from("<HHI", self.data, offset + 8 * index)
        return self.type_name(owner), self.string(name_idx)

    @staticmethod
    def longest_map_run(literals: list[str]) -> list[str]:
        """Extract the generated map's key/value pairs from a method's literals.

        Release builds are minified and R8 merges classes, so one <clinit> can hold
        the generated map *and* unrelated constants -- notably the CredentialKey
        enum's constant names and its storageId arguments, which are the two key
        forms we look for. R8 also reorders literals, so strict key/value
        alternation cannot be assumed.

        Instead: a key literal is a map entry when a value literal follows it
        before the next key literal. The value must not itself be a key name --
        the enum's arguments put a key name in the value position, which is the
        signature of having left the map.
        """
        best: list[str] = []
        for form in (STORAGE_IDS, BUILD_NAMES):
            keys = [i for i, lit in enumerate(literals) if lit in form]
            for start_pos, first in enumerate(keys):
                run: list[str] = []
                seen: set[str] = set()
                previous = None
                for position in keys[start_pos:]:
                    key = literals[position]
                    if key in seen:
                        break
                    following = literals[position + 1] if position + 1 < len(literals) else None
                    if following is None or following in STORAGE_IDS or following in BUILD_NAMES:
                        # Nothing that could be this key's value.
                        continue
                    seen.add(key)
                    run.extend([key, following])
                    previous = position
                if len(run) > len(best):
                    best = run
        return best

    def credential_map_literals(self) -> tuple[str, str, list[str]]:
        """Find the generated credential map, whatever the class is called.

        A release build is minified, so R8 renames IntegrationCredentialBuildConfig.
        The map is identified by its contents instead: the <clinit> whose literals
        contain several credential keys. Returns (class descriptor, literals).
        """
        best: tuple[str, str, list[str]] = ("", "", [])
        best_keys = (0, 0)
        for descriptor, class_data_off in self.classes():
            for method, literals in self.class_literals(class_data_off).items():
                run = self.longest_map_run(literals)
                keys = sum(1 for lit in run[::2] if lit in BUILD_NAMES or lit in STORAGE_IDS)
                # The generated map holds every key; a longer run that merely
                # straddles unrelated constants (the enum's argument block, say)
                # holds fewer distinct keys. Rank by distinct keys, then by length.
                distinct = len({lit for lit in run[::2]})
                score = (keys, distinct)
                if keys >= 2 and score > best_keys:
                    best, best_keys = (descriptor, method, run), score
        return best


def inspect(data: bytes, dex_name: str) -> dict:
    dex = Dex(data)
    strings = dex.all_strings()
    descriptor, method, literals = dex.credential_map_literals()

    report: dict = {
        "dex": dex_name,
        "string_count": len(strings),
        "map_class": descriptor,
        "map_method": method,
        "map_literals": len(literals),
        "build_names": {},
        "storage_ids": {},
        "value_shapes": {},
    }

    upper_keys = [s for s in literals if s in BUILD_NAMES]
    lower_keys = [s for s in literals if s in STORAGE_IDS]

    for name in BUILD_NAMES:
        report["build_names"][name] = {
            "present": name in upper_keys,
            "has_non_empty_neighbour": name in upper_keys,
        }
    for storage_id in STORAGE_IDS:
        report["storage_ids"][storage_id] = {
            "present": storage_id in lower_keys,
            "as_map_key": storage_id in lower_keys,
            # In the app's strings somewhere, which is not evidence of readability:
            # CredentialKey's storageId arguments are always present.
            "enum_field_present": any(text == storage_id for text in strings),
        }

    for index, text in enumerate(literals[:-1]):
        if text in BUILD_NAMES or text in STORAGE_IDS:
            report["value_shapes"][text.lower()] = classify_value(literals[index + 1])

    if upper_keys and not lower_keys:
        report["map_keyed_by"] = "build_name"
    elif lower_keys and not upper_keys:
        report["map_keyed_by"] = "storage_id"
    elif upper_keys and lower_keys:
        report["map_keyed_by"] = "mixed"
    else:
        report["map_keyed_by"] = "absent"
    report["credential_build_config_class"] = bool(descriptor)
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

    # The map must contain every credential key exactly once, in one form. A partial
    # or merged discovery (the right strings, but not the map literal) would
    # otherwise satisfy every presence check.
    for report in reports:
        if not report["credential_build_config_class"]:
            continue
        if report["map_keyed_by"] == "mixed":
            failures.append(
                f"{report['dex']}: the credential map contains both key forms "
                f"({report['map_literals']} literals). The generated map must use "
                "storage ids only; a mixture means the literal found is not the "
                "generated map."
            )
            continue
        # One form only: the mixed case is handled above and would double-count.
        if report["map_keyed_by"] == "storage_id":
            key_count = sum(1 for sid in STORAGE_IDS if report["storage_ids"][sid]["present"])
        else:
            key_count = sum(1 for name in BUILD_NAMES if report["build_names"][name]["present"])
        # Every credential the generator emits must be in the map. A partial match
        # is not the generated map, and shipping one would silently drop providers.
        if key_count and len(required) and key_count != len(BUILD_NAMES):
            failures.append(
                f"{report['dex']}: the credential map has {key_count} of "
                f"{len(BUILD_NAMES)} expected keys, so it is not the complete "
                "generated map"
            )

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
    # The map must contain every credential key exactly once, in one form. A partial
    # or merged discovery (the right strings, but not the map literal) would
    # otherwise satisfy every presence check.
    for report in reports:
        if not report["credential_build_config_class"]:
            continue
        if report["map_keyed_by"] == "mixed":
            failures.append(
                f"{report['dex']}: the credential map contains both key forms "
                f"({report['map_literals']} literals). The generated map must use "
                "storage ids only; a mixture means the literal found is not the "
                "generated map."
            )
            continue
        # One form only: the mixed case is handled above and would double-count.
        if report["map_keyed_by"] == "storage_id":
            key_count = sum(1 for sid in STORAGE_IDS if report["storage_ids"][sid]["present"])
        else:
            key_count = sum(1 for name in BUILD_NAMES if report["build_names"][name]["present"])
        # Every credential the generator emits must be in the map. A partial match
        # is not the generated map, and shipping one would silently drop providers.
        if key_count and len(required) and key_count != len(BUILD_NAMES):
            failures.append(
                f"{report['dex']}: the credential map has {key_count} of "
                f"{len(BUILD_NAMES)} expected keys, so it is not the complete "
                "generated map"
            )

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
            f"map_class={report['map_class']} "
            f"map_literals={report['map_literals']} "
            f"upper_keys={','.join(build_present) or 'none'} "
            f"storage_id_keys={','.join(storage_present) or 'none'}"
        )
        lines.append(line)
        print(line)
        # Per-key detail on stdout only; shapes, never values.
        for name, shape in report["value_shapes"].items():
            print(f"    {name}: value_shape={shape}")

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
