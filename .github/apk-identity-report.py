#!/usr/bin/env python3
"""Report what an APK actually is, and its SHA-256, without trusting the build log.

Why this exists
---------------
A CI job that says "APKs uploaded" proves nothing about the bytes a tester will
install. The package id, version code/name and signing identity are read here
from the APK files themselves (``aapt2 dump badging`` and ``apksigner verify
--print-certs``), and each file's SHA-256 is computed locally. That makes the
values in the report checkable against the file the tester downloads instead of
being a restatement of what the Gradle config was supposed to do.

The report is published as check-run annotations because the workflow job log is
not always retrievable from the API. Only metadata is printed: no APK contents,
no generated Kotlin sources, and therefore no credential values.

Usage
-----
    apk-identity-report.py [--notice] [--emit-json PATH] [--version-file PATH]
                          [--expect-package ID] [--aapt2 PATH] [--apksigner PATH]
                          APK [APK ...]

Exit codes: 0 when every APK was inspected and every expectation held, 1 when an
APK could not be inspected or a package/version expectation failed.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

DEBUG_SIGNER_MARKERS = ("CN=Android Debug", "O=Android")


def sha256_of(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def build_tools_dirs() -> list[Path]:
    candidates: list[Path] = []
    for variable in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        root = os.environ.get(variable)
        if not root:
            continue
        build_tools = Path(root) / "build-tools"
        if build_tools.is_dir():
            # Highest version first; the newest build-tools understands the
            # newest APK format. A caller may also point at the version dir.
            candidates.extend(sorted(build_tools.iterdir(), reverse=True))
    return candidates


def find_tool(explicit: str | None, name: str) -> str | None:
    if explicit:
        # An explicit path is used as given, even if absent, so a typo fails
        # visibly instead of silently falling back to some other SDK.
        return explicit
    from_path = shutil.which(name)
    if from_path:
        return from_path
    for directory in build_tools_dirs():
        candidate = directory / name
        if candidate.is_file():
            return str(candidate)
    return None


def run(tool: str, args: list[str]) -> tuple[int, str]:
    try:
        result = subprocess.run(
            [tool, *args],
            capture_output=True,
            text=True,
            check=False,
        )
    except OSError as error:
        # An unusable tool must degrade to "unknown", never crash the report:
        # the checksum below is still worth publishing.
        return 127, f"{tool} could not be executed: {error}"
    # aapt2 prints badging on stdout; apksigner prints certificates on stdout
    # too, but keeps some diagnostics on stderr.
    return result.returncode, result.stdout + result.stderr


def parse_badging(output: str) -> dict[str, str]:
    values: dict[str, str] = {}
    package = re.search(
        r"package:\s+name='([^']*)'\s+versionCode='([^']*)'\s+versionName='([^']*)'",
        output,
    )
    if package:
        values["package"] = package.group(1)
        values["version_code"] = package.group(2)
        values["version_name"] = package.group(3)
    native = re.search(r"native-code:\s*(.+)", output)
    if native:
        values["abis"] = " ".join(re.findall(r"'([^']+)'", native.group(1)))
    minimum = re.search(r"^sdkVersion:'([^']*)'", output, re.MULTILINE)
    if minimum:
        values["min_sdk"] = minimum.group(1)
    target = re.search(r"^targetSdkVersion:'([^']*)'", output, re.MULTILINE)
    if target:
        values["target_sdk"] = target.group(1)
    return values


def parse_certs(output: str) -> dict[str, str]:
    values: dict[str, str] = {}
    dn = re.search(r"Signer #1 certificate DN:\s*(.+)", output)
    if dn:
        values["signer_dn"] = dn.group(1).strip()
    digest = re.search(r"Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F]+)", output)
    if digest:
        values["signer_sha256"] = digest.group(1).lower()
    schemes = re.findall(r"Verified using (v\d) scheme[^:]*:\s*(true|false)", output)
    if schemes:
        values["schemes"] = ",".join(name for name, ok in schemes if ok == "true")
    return values


APK_SIG_BLOCK_MAGIC = b"APK Sig Block 42"
V2_SCHEME_ID = 0x7109871A
# v3, v3.1 and v3.2 repeat v2's structure with extra fields *after* the
# certificates, so the same walk extracts their signer certificates.
SIGNER_BLOCK_IDS = (0x7109871A, 0xF05368C0, 0x1B93AD61)


def signing_block_pairs(path: Path) -> dict[int, bytes]:
    """Return the (id -> value) pairs of the APK Signing Block, or {} if none."""
    try:
        size = path.stat().st_size
        window = 1024 * 1024  # the block sits immediately before the central dir
        start = max(0, size - window)
        with path.open("rb") as handle:
            handle.seek(start)
            tail = handle.read()
        marker = tail.rfind(APK_SIG_BLOCK_MAGIC)
        if marker < 0:
            return {}
        # Layout, all little-endian:
        #   [uint64 size-of-block][pairs...][uint64 same-size][16-byte magic]
        # where "size-of-block" counts everything after its own 8 bytes, so the
        # block starts at marker - 8 (the size field) - block_size.
        block_size = int.from_bytes(tail[marker - 8:marker], "little")
        block_start = marker - 8 - block_size
        if block_start < 0:
            return {}
        pairs_blob = tail[block_start:marker - 8]
        pairs: dict[int, bytes] = {}
        offset = 0
        while offset + 12 <= len(pairs_blob):
            length = int.from_bytes(pairs_blob[offset:offset + 8], "little")
            if length < 4 or offset + 8 + length > len(pairs_blob):
                break
            pair_id = int.from_bytes(pairs_blob[offset + 8:offset + 12], "little")
            pairs[pair_id] = pairs_blob[offset + 12:offset + 8 + length]
            offset += 8 + length
        return pairs
    except (OSError, ValueError):
        return {}


def v2_certificates(path: Path) -> list[bytes]:
    """Extract signer certificates from the v2/v3 schemes (untrusted bytes)."""
    pairs = signing_block_pairs(path)
    found: list[bytes] = []
    for scheme_id in SIGNER_BLOCK_IDS:
        if pairs.get(scheme_id):
            found.extend(_certificates_from_scheme_value(pairs[scheme_id]))
    return found


def _certificates_from_scheme_value(value: bytes) -> list[bytes]:
    if not value:
        return []
    try:
        # v2 value: [length-prefixed signers]; signer: signed data, signatures,
        # public key. Signed data: digests, certificates, additional attributes.
        offset = 0
        signers_len = int.from_bytes(value[offset:offset + 4], "little")
        offset += 4
        signer_end = offset + signers_len
        certificates: list[bytes] = []
        while offset < signer_end:
            signer_len = int.from_bytes(value[offset:offset + 4], "little")
            offset += 4
            signer_stop = offset + signer_len
            signed_len = int.from_bytes(value[offset:offset + 4], "little")
            offset += 4
            signed_end = offset + signed_len
            digests_len = int.from_bytes(value[offset:offset + 4], "little")
            offset += 4 + digests_len
            certs_len = int.from_bytes(value[offset:offset + 4], "little")
            offset += 4
            certs_end = offset + certs_len
            while offset < certs_end:
                cert_len = int.from_bytes(value[offset:offset + 4], "little")
                offset += 4
                certificates.append(value[offset:offset + cert_len])
                offset += cert_len
            offset = signer_stop if signer_stop > signed_end else signed_end
        return certificates
    except (ValueError, IndexError):
        return []




def v1_signature_entries(path: Path) -> list[str]:
    try:
        with zipfile.ZipFile(path) as archive:
            return [
                name
                for name in archive.namelist()
                if name.startswith("META-INF/") and name.upper().endswith((".RSA", ".DSA", ".EC"))
            ]
    except (zipfile.BadZipFile, OSError):
        return []


def has_signing_block(path: Path, window: int = 8 * 1024 * 1024) -> bool:
    """v2+ schemes live in a block just before the central directory."""
    try:
        size = path.stat().st_size
        with path.open("rb") as handle:
            handle.seek(max(0, size - window))
            return APK_SIG_BLOCK_MAGIC in handle.read()
    except OSError:
        return False


def classify_signer(dn: str, verified: bool, v1: bool, block: bool,
                    certificates: list[bytes]) -> str:
    """Signed-ness comes from the file; the key identity is a bonus when known.

    apksigner's exit status is the authority on whether Android will accept the
    signature. The DN only says *which* key it was, so a build-tools version whose
    output this script cannot parse must not turn a verified APK into an
    "unsigned" one.
    """
    signed = verified or v1 or block
    if not signed:
        return "unsigned"
    if not verified:
        return "signed-unverified"
    if not dn:
        return "signed"
    if any(marker in dn for marker in DEBUG_SIGNER_MARKERS):
        return "debug-signed"
    # apksigner does not always print the subject, but the signing block always
    # carries the certificate. The Android debug keystore's subject is a stable
    # string, so the DER itself identifies a debug key without ASN.1 parsing.
    for certificate in certificates:
        if b"Android Debug" in certificate:
            return "debug-signed"
    return "custom-signed" if certificates else "signed"


def read_version_file(path: Path) -> dict[str, str]:
    values: dict[str, str] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, _, value = line.partition("=")
        values[key.strip()] = value.strip()
    return values


def abis_from_zip(path: Path) -> str:
    """Fallback when aapt2 is unavailable: ABIs are lib/<abi>/ entries."""
    try:
        with zipfile.ZipFile(path) as archive:
            abis = sorted(
                {
                    name.split("/")[1]
                    for name in archive.namelist()
                    if name.startswith("lib/") and name.count("/") >= 2
                }
            )
    except (zipfile.BadZipFile, OSError):
        return ""
    return " ".join(abis)


def inspect(path: Path, aapt2: str | None, apksigner: str | None) -> dict[str, str]:
    record: dict[str, str] = {
        "file": path.name,
        "size_bytes": str(path.stat().st_size),
        "sha256": sha256_of(path),
    }
    if aapt2:
        code, output = run(aapt2, ["dump", "badging", str(path)])
        if code == 0:
            record.update(parse_badging(output))
    if "abis" not in record:
        abis = abis_from_zip(path)
        if abis:
            record["abis"] = abis
    if apksigner:
        # Non-zero means apksigner judged the APK unverified, which is itself
        # worth reporting rather than hiding.
        code, output = run(
            apksigner,
            ["verify", "--print-certs", "--verbose", str(path)],
        )
        record["signature_verified"] = "true" if code == 0 else "false"
        record["signer_tool_output"] = "\n".join(
            line for line in output.splitlines() if line.strip()
        )
    record.update(parse_certs(record.get("signer_tool_output", "")))
    v1_entries = v1_signature_entries(path)
    signing_block = has_signing_block(path)
    record["v1_entries"] = str(len(v1_entries))
    record["signing_block"] = "true" if signing_block else "false"
    certificates = v2_certificates(path)
    if certificates:
        # Cryptographic key identity: two APKs with the same fingerprint install
        # over each other; different fingerprints do not.
        record["key_sha256"] = hashlib.sha256(certificates[0]).hexdigest()
    record["signing"] = classify_signer(
        record.get("signer_dn", ""),
        record.get("signature_verified") == "true",
        bool(v1_entries),
        signing_block,
        certificates,
    )
    return record


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apks", nargs="+", type=Path)
    parser.add_argument("--notice", action="store_true", help="emit ::notice:: annotations")
    parser.add_argument("--emit-json", type=Path, help="write the report as JSON")
    parser.add_argument(
        "--version-file",
        type=Path,
        help="streambridge.version.properties; asserts the APK version matches it",
    )
    parser.add_argument("--expect-package", help="required applicationId")
    parser.add_argument("--aapt2", help="path to aapt2 (else ANDROID_HOME or PATH)")
    parser.add_argument("--apksigner", help="path to apksigner (else ANDROID_HOME or PATH)")
    parser.add_argument(
        "--explain-signing",
        action="store_true",
        help="quote apksigner output when a signer's identity could not be parsed",
    )
    args = parser.parse_args(argv)

    apks = [apk for apk in args.apks if apk.is_file()]
    missing = [str(apk) for apk in args.apks if not apk.is_file()]
    if not apks:
        print("::error::No APK files were found to inspect.", file=sys.stderr)
        return 1

    aapt2 = find_tool(args.aapt2, "aapt2")
    apksigner = find_tool(args.apksigner, "apksigner")
    if not aapt2:
        print("::warning::aapt2 was not found; package and version fields are unavailable.")
    if not apksigner:
        print("::warning::apksigner was not found; signing status is reported as unknown.")

    expected: dict[str, str] = {}
    if args.version_file and args.version_file.is_file():
        props = read_version_file(args.version_file)
        if props.get("STREAMBRIDGE_VERSION_NAME"):
            expected["version_name"] = props["STREAMBRIDGE_VERSION_NAME"]
        if props.get("STREAMBRIDGE_VERSION_CODE"):
            expected["version_code"] = props["STREAMBRIDGE_VERSION_CODE"]
    if args.expect_package:
        expected["package"] = args.expect_package

    failures: list[str] = []
    records: list[dict[str, str]] = []
    notice_lines: list[str] = []
    for apk in apks:
        record = inspect(apk, aapt2, apksigner)
        records.append(record)

        for field, wanted in expected.items():
            actual = record.get(field, "")
            if actual != wanted:
                failures.append(
                    f"{apk.name}: expected {field}={wanted!r}, APK reports {actual!r}"
                )

        detail = " ".join(
            f"{field}={record[field]}"
            for field in (
                "package",
                "version_name",
                "version_code",
                "abis",
                "signing",
                "signature_verified",
            )
            if record.get(field)
        )
        if record.get("key_sha256"):
            detail += f" key_sha256={record['key_sha256']}"
        line = f"{apk.name} sha256={record['sha256']} size={record['size_bytes']} {detail}".strip()
        print(line)
        if args.notice:
            notice_lines.append(line)
        if record.get("signing") == "unsigned":
            failures.append(
                f"{apk.name}: no signature was found, so Android will refuse to install it"
            )
        elif record.get("signing") == "signed-unverified":
            failures.append(
                f"{apk.name}: apksigner rejected the signature, so Android may refuse to install it"
            )
        elif record.get("signing") == "signed" and args.explain_signing:
            # Signed, but which key is unknown. Cert details are public metadata,
            # so quoting the tool is safe and is the only way to fix the parser.
            for line in record.get("signer_tool_output", "").splitlines()[:3]:
                print(f"::notice::apksigner ({apk.name}): {line}")

    if missing:
        for path in missing:
            failures.append(f"{path}: not found")

    # A tester installs over a previous build; if the APKs of one set were
    # signed by different keys, some of them would refuse to install over the
    # others.
    digests = {
        record.get("signer_sha256") or record.get("key_sha256")
        for record in records
        if record.get("signer_sha256") or record.get("key_sha256")
    }
    if len(digests) > 1:
        failures.append(
            "APKs in this set are signed by different keys: "
            + ", ".join(sorted(digests))
        )

    if args.emit_json:
        args.emit_json.parent.mkdir(parents=True, exist_ok=True)
        args.emit_json.write_text(
            json.dumps({"apks": records, "expected": expected}, indent=2) + "\n",
            encoding="utf-8",
        )

    # GitHub keeps at most 10 annotations per step. Exceeding that budget does
    # not truncate politely: the last annotations are dropped, which is how the
    # checksums disappeared while ten diagnostic lines survived. Emit one line
    # per APK, never more than the budget, and send the rest to stdout.
    if args.notice and notice_lines:
        for line in notice_lines[:10]:
            print(f"::notice::{line}")
        for line in notice_lines[10:]:
            print(f"(annotation budget reached, stdout only) {line}")

    for failure in failures:
        print(f"::error::{failure}")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
