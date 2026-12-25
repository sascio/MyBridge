#!/usr/bin/env python3
"""Fail closed unless this APK is verified and signed by the runner's debug key."""
import hashlib
import json
import os
import subprocess
import sys
import zipfile
from pathlib import Path

REQUIRED = {
    "libaiostreams_native.so",
    "libaiostreams_ass.so",
    "libnuvio_swvideo.so",
    "libnuvio_usenet.so",
    "libsherpa-onnx-jni.so",
}
SIGNING_MAGIC = b"APK Sig Block 42"
SIGNER_IDS = {0x7109871A, 0xF05368C0, 0x1B93AD61}


def lp(data: bytes, offset: int) -> tuple[bytes, int]:
    if offset + 4 > len(data):
        raise ValueError("Truncated APK signer length")
    end = offset + 4 + int.from_bytes(data[offset:offset + 4], "little")
    if end > len(data):
        raise ValueError("Truncated APK signer data")
    return data[offset + 4:end], end


def signer_certificates(apk: Path, central: int) -> set[bytes]:
    # APK signing block ends immediately before the central directory. Seek
    # from that location, not from EOF: big APKs may have multi-MiB directories.
    with apk.open("rb") as f:
        if central < 24:
            raise ValueError("Missing APK signing block")
        f.seek(central - 24)
        footer = f.read(24)
        size = int.from_bytes(footer[:8], "little")
        if footer[8:] != SIGNING_MAGIC or not 24 <= size <= min(central - 8, 32 * 1024 * 1024):
            raise ValueError("Invalid APK signing block")
        f.seek(central - size - 8)
        if int.from_bytes(f.read(8), "little") != size:
            raise ValueError("APK signing block sizes disagree")
        pairs = f.read(size - 24)
    certs = set()
    seen_ids = set()
    pos = 0
    while pos < len(pairs):
        if pos + 12 > len(pairs):
            raise ValueError("Truncated APK signing pair")
        length = int.from_bytes(pairs[pos:pos + 8], "little")
        end = pos + 8 + length
        if length < 4 or end > len(pairs):
            raise ValueError("Invalid APK signing pair length")
        scheme = int.from_bytes(pairs[pos + 8:pos + 12], "little")
        if scheme in SIGNER_IDS:
            if scheme in seen_ids:
                raise ValueError("Duplicate APK signer scheme")
            seen_ids.add(scheme)
            value = pairs[pos + 12:end]
            signers, consumed = lp(value, 0)
            if consumed != len(value) or not signers:
                raise ValueError("Invalid APK signer sequence")
            signer, consumed = lp(signers, 0)
            if consumed != len(signers):
                raise ValueError("APK has more than one signer")
            signed_data, _ = lp(signer, 0)
            _, offset = lp(signed_data, 0)  # content digests
            cert_list, _ = lp(signed_data, offset)
            # First cert in the signed certificate chain is the signing cert.
            cert, offset = lp(cert_list, 0)
            if not cert:
                raise ValueError("Empty APK signer certificate")
            while offset < len(cert_list):
                _, offset = lp(cert_list, offset)
            certs.add(cert)
        pos = end
    if not certs:
        raise ValueError("No v2/v3 APK signer certificate found")
    return certs


def runner_debug_certificate() -> bytes:
    # AGP's default debug keystore is generated for this runner, not a release
    # key. Read only its public certificate using the standard debug password.
    if user_home := os.environ.get("ANDROID_USER_HOME"):
        path = Path(user_home) / "debug.keystore"
    elif sdk_home := os.environ.get("ANDROID_SDK_HOME"):
        path = Path(sdk_home) / ".android/debug.keystore"
    else:
        path = Path.home() / ".android/debug.keystore"
    if not path.is_file():
        raise ValueError("Runner's Android debug keystore is missing")
    result = subprocess.run(["keytool", "-exportcert", "-alias", "androiddebugkey",
                             "-keystore", str(path), "-storepass", "android"],
                            capture_output=True, check=False)
    if result.returncode or not result.stdout:
        raise ValueError("Could not read runner debug certificate")
    return result.stdout


def verify(apk: Path, report: Path, expected_cert: bytes) -> None:
    records = json.loads(report.read_text())["apks"]
    if len(records) != 1:
        raise ValueError("Expected exactly one APK identity")
    record = records[0]
    if record.get("signature_verified") != "true":
        raise ValueError("APK signature verification failed")
    with apk.open("rb") as f:
        if record.get("sha256") != hashlib.file_digest(f, "sha256").hexdigest():
            raise ValueError("APK identity report does not match this file")
    if record.get("package") != "com.streambridge.app":
        raise ValueError("Unexpected package identity")
    with zipfile.ZipFile(apk) as z:
        native = {n for n in z.namelist() if n.startswith("lib/") and n.endswith(".so")}
        central = z.start_dir
    if not expected_cert or signer_certificates(apk, central) != {expected_cert}:
        raise ValueError("APK signer does not match the runner debug certificate")
    abis = {n.split("/")[1] for n in native}
    if abis != {"arm64-v8a"}:
        raise ValueError("Expected exactly arm64-v8a, found " + ", ".join(sorted(abis)))
    names = {n.rsplit("/", 1)[1] for n in native}
    if missing := REQUIRED - names:
        raise ValueError("Missing native libraries: " + ", ".join(sorted(missing)))


if __name__ == "__main__":
    try:
        cert = runner_debug_certificate()
        verify(Path(sys.argv[1]), Path(sys.argv[2]), cert)
    except (ValueError, OSError, KeyError, zipfile.BadZipFile) as exc:
        print(f"::error::{exc}")
        sys.exit(1)
    print("Verified single ARM64 StreamBridge APK and required native libraries; signature matches runner debug certificate SHA-256 " + hashlib.sha256(cert).hexdigest())
