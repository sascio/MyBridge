#!/usr/bin/env python3
"""Fail closed unless the phone-test APK is genuinely a single ARM64 debug build."""
import json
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

def verify(apk: Path, report: Path) -> None:
    records = json.loads(report.read_text())["apks"]
    if len(records) != 1:
        raise ValueError("Expected exactly one APK identity")
    record = records[0]
    if record.get("signature_verified") != "true" or record.get("signing") != "debug-signed":
        raise ValueError("Fast phone test requires verified debug signing")
    if record.get("package") != "com.streambridge.app":
        raise ValueError("Unexpected package identity")
    with zipfile.ZipFile(apk) as z:
        native = {n for n in z.namelist() if n.startswith("lib/") and n.endswith(".so")}
    abis = {n.split("/")[1] for n in native}
    if abis != {"arm64-v8a"}:
        raise ValueError("Expected exactly arm64-v8a, found " + ", ".join(sorted(abis)))
    names = {n.rsplit("/", 1)[1] for n in native}
    if missing := REQUIRED - names:
        raise ValueError("Missing native libraries: " + ", ".join(sorted(missing)))

if __name__ == "__main__":
    try:
        verify(Path(sys.argv[1]), Path(sys.argv[2]))
    except (ValueError, OSError, KeyError, zipfile.BadZipFile) as exc:
        print(f"::error::{exc}")
        sys.exit(1)
    print("Verified single ARM64 debug-signed StreamBridge APK and required native libraries")
