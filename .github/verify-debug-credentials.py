#!/usr/bin/env python3
"""Inspect actual unminified Kotlin map creation, not coincidental DEX strings.

D8 may reuse one register containing an empty string for several map entries.
The release/R8 literal-order heuristic therefore misses optional entries. Decode
the exact generated class's straight-line initializer, register operands and
Kotlin Pair calls until the values map is stored. Fail closed on unrecognized
instructions, incomplete mappings, duplicates, wrong keys or blank required IDs.
Never output string values.
"""
import importlib.util
import json
import sys
from pathlib import Path

SPEC = importlib.util.spec_from_file_location("credential_dex", Path(__file__).with_name("apk-credential-inspect.py"))
assert SPEC and SPEC.loader
mod = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(mod)
REQUIRED = {"trakt_client_id", "simkl_client_id", "mdblist_client_id"}

def decode_map(words, string, method_target, field_target):
    registers = {}
    pairs = {}
    map_created = False
    pc = 0
    while pc < len(words):
        word = words[pc]
        op = word & 0xff
        aa, a, b = word >> 8, (word >> 8) & 15, word >> 12
        if op in (0x1a, 0x1b):  # const-string (jumbo)
            index = words[pc+1] if op == 0x1a else words[pc+1] | (words[pc+2] << 16)
            registers[aa] = string(index)
            width = 2 if op == 0x1a else 3
        elif op in (0x01, 0x04, 0x07):  # move, move-wide, move-object
            registers[a] = registers.get(b)
            width = 1
        elif op in (0x02, 0x05, 0x08):
            registers[aa] = registers.get(words[pc+1])
            width = 2
        elif op in (0x03, 0x06, 0x09):
            registers[words[pc+1]] = registers.get(words[pc+2])
            width = 3
        elif op in range(0x6e, 0x73) or op in range(0x74, 0x79):  # invoke-[kind][/range]
            target, name = method_target(words[pc+1])
            if op < 0x74:
                args_word = words[pc+2]
                args = [(args_word >> (4*i)) & 15 for i in range(4)] + [a]
                args = args[:b]
            else:
                args = list(range(words[pc+2], words[pc+2] + aa))
            is_tuple = target.startswith("Lkotlin/TuplesKt") and name == "to" and len(args) == 2
            is_pair = target == "Lkotlin/Pair;" and name == "<init>" and len(args) == 3
            if is_tuple or is_pair:
                key, value = (registers.get(i) for i in args[-2:])
                if key not in mod.STORAGE_IDS or key in pairs or not isinstance(value, str):
                    raise ValueError("Generated map Pair arguments were invalid or duplicated")
                pairs[key] = value
            if target.startswith("Lkotlin/collections/MapsKt") and name == "mapOf":
                map_created = True
            width = 3
        elif op == 0x69:  # sput-object
            owner, field = field_target(words[pc+1])
            if owner == mod.CLASS_DESCRIPTOR and field == "values":
                if not map_created or set(pairs) != set(mod.STORAGE_IDS):
                    raise ValueError("Incomplete generated credential map")
                if any(not pairs[key].strip() for key in REQUIRED):
                    raise ValueError("Required compiled credential is blank")
                if pairs["trakt_client_secret"].strip():
                    raise ValueError("Unexpected Trakt secret in PKCE build")
                return {key: bool(value.strip()) for key, value in pairs.items()}
            width = 2
        elif op == 0x12:  # const/4
            registers.pop(a, None)
            width = 1
        elif op in (0x13, 0x15, 0x16, 0x19, 0x1c, 0x22, 0x60, 0x61, 0x62, 0x63, 0x64, 0x65, 0x66):
            registers.pop(aa, None)
            width = 2
        elif op in (0x14, 0x17):
            registers.pop(aa, None)
            width = 3
        elif op == 0x18:
            registers.pop(aa, None)
            width = 5
        elif op == 0x23:  # new-array
            registers.pop(a, None)
            width = 2
        elif op == 0x1f:  # check-cast (retains reference)
            width = 2
        elif op in (0x24, 0x25):  # filled-new-array
            width = 3
        elif op in (0x0a, 0x0b, 0x0c):  # move-result
            registers.pop(aa, None)
            width = 1
        elif op in range(0x4b, 0x52) or op in range(0x67, 0x6e):  # array/static stores
            width = 2
        elif op == 0x00 and word == 0x00:  # nop, not a payload
            width = 1
        else:
            raise ValueError(f"Unexpected DEX opcode 0x{op:02x} before credential map assignment")
        pc += width
    raise ValueError("Generated credential map field assignment not found")

def verify(apk):
    matches = []
    for _, data in mod.iter_dex(apk):
        dex = mod.Dex(data)
        for descriptor, offset in dex.classes():
            if descriptor != mod.CLASS_DESCRIPTOR:
                continue
            init = dex.class_instruction_words(offset).get("<clinit>")
            if not init:
                raise ValueError("Generated credential initializer not found")
            matches.append(decode_map(init, dex.string, dex.method_target, dex.field_target))
    if len(matches) != 1:
        raise ValueError("Expected exactly one unminified credential build-config class")
    return matches[0]

if __name__ == "__main__":
    try:
        result = verify(Path(sys.argv[1]))
        report = Path(sys.argv[2])
        report.write_text(json.dumps({"storage_ids": result}, indent=2) + "\n")
        print("Verified all nine generated map entries; required client IDs present (values omitted)")
    except Exception as exc:
        # Never echo unknown parser exceptions (they may contain a source string).
        reason = str(exc) if type(exc) == ValueError and str(exc).startswith(("Generated", "Required", "Incomplete", "Unexpected", "Expected")) else "DEX validation failed"
        print(f"::error::{reason}")
        sys.exit(1)
