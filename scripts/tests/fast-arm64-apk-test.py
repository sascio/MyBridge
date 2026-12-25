#!/usr/bin/env python3
"""Exercise the fast APK gate with structurally realistic signing blocks."""
import hashlib
import importlib.util
import json
import os
import subprocess
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location("fast_arm64", Path(__file__).resolve().parents[2] / ".github/verify-fast-arm64-apk.py")
assert SPEC and SPEC.loader
mod = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(mod)
CERT = b"synthetic public debug certificate"


def lp(payload):
    return len(payload).to_bytes(4, "little") + payload


def signing_block(cert, extra_signer=False, other_scheme=None):
    def pair(scheme, cert, multi=False):
        signer = lp(lp(b"digest") + lp(lp(cert)) + lp(b"attributes")) + lp(b"signature") + lp(b"key")
        value = lp(lp(signer) * (2 if multi else 1))
        payload = scheme.to_bytes(4, "little") + value
        return len(payload).to_bytes(8, "little") + payload
    pairs = pair(0x7109871A, cert, extra_signer)
    if other_scheme:
        pairs += pair(0xF05368C0, other_scheme)
    size = (len(pairs) + 24).to_bytes(8, "little")
    return size + pairs + size + mod.SIGNING_MAGIC


class FastArm64ApkTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.apk = Path(self.temp.name) / "app.apk"
        self.report = Path(self.temp.name) / "identity.json"

    def make(self, names=None, abis=("arm64-v8a",), signing="signed", verified="true", package="com.streambridge.app", cert=CERT, large=False, multi=False, other_scheme=None, with_block=True):
        names = mod.REQUIRED if names is None else names
        with zipfile.ZipFile(self.apk, "w") as z:
            for abi in abis:
                for name in names:
                    z.writestr(f"lib/{abi}/{name}", b"fixture")
            if large:
                for i in range(6500):
                    z.writestr("assets/" + "longfilename" * 15 + str(i), b"")
        if with_block:
            # Real ZIP central directory geometry, not an appended fake block.
            with zipfile.ZipFile(self.apk) as z:
                central = z.start_dir
            data = self.apk.read_bytes()
            eocd = data.rfind(b"PK\x05\x06")
            block = signing_block(cert, multi, other_scheme)
            self.apk.write_bytes(data[:central] + block + data[central:eocd + 16]
                                 + (central + len(block)).to_bytes(4, "little") + data[eocd + 20:])
        with self.apk.open("rb") as f:
            digest = hashlib.file_digest(f, "sha256").hexdigest()
        self.report.write_text(json.dumps({"apks": [{"signing": signing, "signature_verified": verified, "package": package, "sha256": digest}]}))

    def verify(self, cert=CERT):
        mod.verify(self.apk, self.report, cert)

    def test_accepts_arm64_even_when_signer_text_missing(self):
        self.make(signing="signed")
        self.verify()

    def test_large_central_directory(self):
        self.make(large=True)
        with zipfile.ZipFile(self.apk) as z:
            self.assertGreater(self.apk.stat().st_size - z.start_dir, 1024 * 1024)
        self.verify()

    def test_rejects_extra_abi(self):
        self.make(abis=("arm64-v8a", "x86_64"))
        with self.assertRaisesRegex(ValueError, "exactly arm64"):
            self.verify()

    def test_rejects_missing_native_library(self):
        self.make(names=mod.REQUIRED - {"libnuvio_usenet.so"})
        with self.assertRaisesRegex(ValueError, "Missing native"):
            self.verify()

    def test_rejects_other_certificate_even_with_debug_label(self):
        self.make(signing="debug-signed", cert=b"production certificate")
        with self.assertRaisesRegex(ValueError, "does not match"):
            self.verify()

    def test_rejects_unverified_signature(self):
        self.make(verified="false")
        with self.assertRaisesRegex(ValueError, "signature verification"):
            self.verify()

    def test_rejects_stale_identity_report(self):
        self.make()
        self.report.write_text(self.report.read_text().replace('"sha256": "', '"sha256": "bad'))
        with self.assertRaisesRegex(ValueError, "report does not match"):
            self.verify()

    def test_rejects_multiple_signers_or_different_scheme_signer(self):
        self.make(multi=True)
        with self.assertRaisesRegex(ValueError, "more than one signer"):
            self.verify()
        self.make(other_scheme=b"other certificate")
        with self.assertRaisesRegex(ValueError, "does not match"):
            self.verify()
        self.make(other_scheme=CERT)
        self.verify()

    def test_missing_block_rejected(self):
        self.make(with_block=False)
        with self.assertRaisesRegex(ValueError, "signing block"):
            self.verify()

    def test_rejects_wrong_package(self):
        self.make(package="com.example.other")
        with self.assertRaisesRegex(ValueError, "package identity"):
            self.verify()

    def test_missing_explicit_key_fails_closed(self):
        with patch.dict(os.environ, {"STREAMBRIDGE_FAST_TEST_KEYSTORE": ""}):
            with self.assertRaisesRegex(ValueError, "path was not provided"):
                mod.runner_debug_certificate()

    def test_workflow_and_gradle_use_the_same_temporary_key(self):
        repo = Path(__file__).resolve().parents[2]
        workflow = (repo / ".github/workflows/fast-arm64-test.yml").read_text()
        gradle = (repo / "androidApp/build.gradle.kts").read_text()
        self.assertIn('mktemp -d "$RUNNER_TEMP/streambridge-fast-signing.XXXXXX"', workflow)
        self.assertIn('STREAMBRIDGE_FAST_TEST_KEYSTORE=%s', workflow)
        self.assertIn('test -s "$STREAMBRIDGE_FAST_TEST_KEYSTORE"', workflow)
        self.assertIn('providers.environmentVariable("STREAMBRIDGE_FAST_TEST_KEYSTORE")', gradle)
        self.assertIn('if (fastTestKeystore != null)', gradle)
        self.assertIn('storeFile = fastTestKeystore', gradle)
        self.assertIn('require(!requireProductionSigning)', gradle)

    def test_runner_keytool_reads_actual_debug_certificate(self):
        directory = Path(self.temp.name)
        key = directory / "debug.keystore"
        subprocess.run(["keytool", "-genkeypair", "-keystore", str(key), "-alias", "androiddebugkey",
                        "-storepass", "android", "-keypass", "android", "-keyalg", "RSA",
                        "-dname", "CN=Android Debug,O=Android,C=US", "-validity", "5"],
                       check=True, capture_output=True)
        with patch.dict(os.environ, {"STREAMBRIDGE_FAST_TEST_KEYSTORE": str(key)}):
            cert = mod.runner_debug_certificate()
        self.assertTrue(cert.startswith(b"\x30"))
        self.make(cert=cert)
        self.verify(cert)

if __name__ == "__main__":
    unittest.main()
