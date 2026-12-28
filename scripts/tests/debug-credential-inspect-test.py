#!/usr/bin/env python3
"""Simulate straight-line D8 instructions reusing a single empty-string register."""
import importlib.util
import unittest
from pathlib import Path
SPEC = importlib.util.spec_from_file_location("inspect_debug", Path(__file__).resolve().parents[2]/".github/verify-debug-credentials.py")
assert SPEC and SPEC.loader
mod = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(mod)


def fixture(*, omit=None, blank=None, duplicate=False, secret=False, wrong_key=False, bad_opcode=False, no_map=False):
    strings = [""]
    words = [0x011a, 0]  # const-string v1, empty. Used repeatedly.
    def literal(reg, value, jumbo=False):
        idx = len(strings)
        strings.append(value)
        words.extend(((reg << 8) | (0x1b if jumbo else 0x1a), idx))
        if jumbo:
            words.append(0)
    for key in mod.mod.STORAGE_IDS:
        if key == omit:
            continue
        name = key.upper() if wrong_key and key == "trakt_client_id" else key
        literal(2, name, jumbo=True)
        if (key in mod.REQUIRED and key != blank) or (key == "trakt_client_secret" and secret):
            literal(3, "synthetic-value")
            val_reg = 3
        else:
            val_reg = 1
        # invoke-static {v2, v1 or v3}, kotlin.TuplesKt.to
        words.extend([0x2071, 0, 2 | val_reg << 4, 0x040c])
        if duplicate and key == "trakt_client_id":
            words.extend([0x2071, 0, 2 | val_reg << 4])
    if bad_opcode:
        words.append(0x0028)  # unhandled branch; fail closed
    if not no_map:
        words.extend([0x1071, 1, 4, 0x040c])
    words.extend([0x0469, 0])  # sput-object v4, config.values
    return mod.decode_map(words, strings.__getitem__,
        lambda i: [("Lkotlin/TuplesKt;", "to"), ("Lkotlin/collections/MapsKt;", "mapOf")][i],
        lambda i: (mod.mod.CLASS_DESCRIPTOR,"values"))


class DebugCredentialTests(unittest.TestCase):
    def test_reused_empty_register_all_keys(self):
        report = fixture()
        self.assertEqual(set(report), set(mod.mod.STORAGE_IDS))
        self.assertTrue(all(report[k] for k in mod.REQUIRED))
        self.assertFalse(report["mdblist_api_key"])
        self.assertFalse(report["wetrakr_api_key"])

    def test_rejects_missing_optional_key(self):
        with self.assertRaisesRegex(ValueError, "Incomplete"):
            fixture(omit="wetrakr_api_key")

    def test_rejects_blank_required_key(self):
        with self.assertRaisesRegex(ValueError, "blank"):
            fixture(blank="simkl_client_id")

    def test_rejects_duplicate_and_wrong_case(self):
        for kwargs in ({"duplicate": True}, {"wrong_key": True}):
            with self.assertRaisesRegex(ValueError, "invalid or duplicated"):
                fixture(**kwargs)

    def test_rejects_pkce_secret(self):
        with self.assertRaisesRegex(ValueError, "Trakt secret"):
            fixture(secret=True)

    def test_rejects_unrecognized_control_flow_and_missing_map_creation(self):
        with self.assertRaisesRegex(ValueError, "opcode"):
            fixture(bad_opcode=True)
        with self.assertRaisesRegex(ValueError, "Incomplete"):
            fixture(no_map=True)


if __name__ == "__main__":
    unittest.main()
