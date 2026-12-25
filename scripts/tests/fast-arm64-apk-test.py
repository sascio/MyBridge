#!/usr/bin/env python3
"""Exercise the fast phone APK verification gate without Android build tools."""
import importlib.util
import json
import tempfile
import unittest
import zipfile
from pathlib import Path

SPEC = importlib.util.spec_from_file_location("fast_arm64", Path(__file__).resolve().parents[2] / ".github/verify-fast-arm64-apk.py")
assert SPEC and SPEC.loader
mod = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(mod)


class FastArm64ApkTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.apk = Path(self.temp.name) / "app.apk"
        self.report = Path(self.temp.name) / "identity.json"

    def make(self, names=None, abis=("arm64-v8a",), signing="debug-signed", verified="true", package="com.streambridge.app"):
        names = mod.REQUIRED if names is None else names
        with zipfile.ZipFile(self.apk, "w") as z:
            for abi in abis:
                for name in names:
                    z.writestr(f"lib/{abi}/{name}", b"fixture")
        self.report.write_text(json.dumps({"apks": [{"signing": signing, "signature_verified": verified, "package": package}]}))

    def test_accepts_arm64(self):
        self.make()
        mod.verify(self.apk, self.report)

    def test_rejects_extra_abi(self):
        self.make(abis=("arm64-v8a", "x86_64"))
        with self.assertRaisesRegex(ValueError, "exactly arm64"):
            mod.verify(self.apk, self.report)

    def test_rejects_missing_native_library(self):
        self.make(names=mod.REQUIRED - {"libnuvio_usenet.so"})
        with self.assertRaisesRegex(ValueError, "Missing native"):
            mod.verify(self.apk, self.report)

    def test_rejects_production_or_unverified_signature(self):
        for signing, verified in (("signed", "true"), ("debug-signed", "false")):
            self.make(signing=signing, verified=verified)
            with self.assertRaisesRegex(ValueError, "debug signing"):
                mod.verify(self.apk, self.report)

    def test_rejects_wrong_package(self):
        self.make(package="com.example.other")
        with self.assertRaisesRegex(ValueError, "package identity"):
            mod.verify(self.apk, self.report)

if __name__ == "__main__":
    unittest.main()
