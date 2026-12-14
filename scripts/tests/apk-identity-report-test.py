#!/usr/bin/env python3
"""Prove the APK identity report reads the APK instead of trusting the build config.

The device-testing report tells a person what package id, version and signing key
their installable file carries. If that report were derived from Gradle properties
or from a hard-coded expectation it would agree with the config and still describe
the wrong bytes. These tests drive the real script against synthetic APK zips --
no Android SDK, no network, no real signature -- and check that the values come
from the file.

Fake ``aapt2``/``apksigner`` shims are used because the runner in this sandbox has
no build-tools; the parsing paths they exercise are the same ones the real tools'
output shapes produce.

Nothing here touches credentials: the fixtures describe package metadata only.
"""
import json
import os
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
SCRIPT = REPO / ".github/apk-identity-report.py"
VERSION_PROPERTIES = REPO / "streambridge.version.properties"


def tree_version():
    """The version this tree declares, so fixtures follow a bump instead of pinning one.

    These fixtures are synthetic APKs, not assertions about which version ships. A
    literal here turns every version bump into a test failure in a file that has
    nothing to do with the bump - which is what happened at 0.1.23.
    """
    name = code = None
    for line in VERSION_PROPERTIES.read_text(encoding="utf-8").splitlines():
        if line.startswith("STREAMBRIDGE_VERSION_NAME="):
            name = line.split("=", 1)[1].strip()
        elif line.startswith("STREAMBRIDGE_VERSION_CODE="):
            code = line.split("=", 1)[1].strip()
    assert name and code, "streambridge.version.properties is missing a version"
    return name, code


TREE_NAME, TREE_CODE = tree_version()

failures = []


def check(name, condition, detail=""):
    if condition:
        print(f"  ok   {name}")
    else:
        print(f"  FAIL {name}" + (f": {detail}" if detail else ""))
        failures.append(name)


BADGING = """package: name='com.streambridge.app' versionCode='{code}' versionName='{name}'
sdkVersion:'26'
targetSdkVersion:'36'
native-code: 'arm64-v8a'
"""

CERTS = """Verifies
Verified using v1 scheme (JAR signing): {v1}
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
Signer #1 certificate DN: {dn}
Signer #1 certificate SHA-256 digest: {digest}
"""


def write_shims(directory, apk_abi="arm64-v8a", code=None, name=None,
                dn="CN=Android Debug,O=Android,C=US",
                digest="aa" * 32, badging=True):
    """Create fake aapt2/apksigner whose output describes one synthetic APK.

    The default version is the tree's own, read from streambridge.version.properties.

    The signer shims honour ``APK_SIGNER_<basename>`` so a test can give two APKs
    in one set different signing keys, which is the case a real set must never
    be in.
    """
    code = code or TREE_CODE
    name = name or TREE_NAME
    aapt2 = directory / "aapt2"
    aapt2.write_text(
        "#!/bin/sh\n"
        + ("cat <<'EOF'\n" + BADGING.format(code=code, name=name) + "EOF\n" if badging else "exit 1\n"),
        encoding="utf-8",
    )
    aapt2.chmod(0o755)
    apksigner = directory / "apksigner"
    # A Python shim: per-APK signer via APK_SIGNER_<sanitised basename>, so one
    # test can hand two APKs different keys.
    apksigner.write_text(
        f"""#!/usr/bin/env python3
import os, re, sys
apk = sys.argv[-1]
key = "APK_SIGNER_" + re.sub(r"[^A-Za-z0-9]", "_", os.path.basename(apk))
dn = os.environ.get(key, {dn!r})
digest = os.environ.get(key + "_DIGEST", {digest!r})
print("Verifies")
print("Verified using v1 scheme (JAR signing): false")
print("Verified using v2 scheme (APK Signature Scheme v2): true")
print("Verified using v3 scheme (APK Signature Scheme v3): true")
print("Signer #1 certificate DN: " + dn)
print("Signer #1 certificate SHA-256 digest: " + digest)
sys.exit(0)
""",
        encoding="utf-8",
    )
    apksigner.chmod(0o755)
    return aapt2, apksigner


SIG_BLOCK_MAGIC = b"APK Sig Block 42"
V2_SCHEME_ID = 0x7109871A


def lp(payload):
    """Length-prefixed, as the v2 scheme structures everything."""
    return len(payload).to_bytes(4, "little") + payload


def v2_block(certificate, scheme_id=None):
    """A minimal but structurally correct APK Signing Block for one cert."""
    signed_data = lp(b"") + lp(lp(certificate)) + lp(b"")
    signer = lp(signed_data) + lp(lp(b"signature")) + lp(b"public-key")
    value = lp(lp(signer))
    pair = (scheme_id or V2_SCHEME_ID).to_bytes(4, "little") + value
    pairs = len(pair).to_bytes(8, "little") + pair
    return pairs + len(pairs).to_bytes(8, "little") + SIG_BLOCK_MAGIC


def make_apk(path, abis=("arm64-v8a",), payload=b"synthetic-apk-bytes", signed=True,
             certificate=None):
    """A zip shaped like an APK (dex + native libs) but not a real one.

    ``signed=True`` appends an APK Signing Block magic so the script's own
    file-level signature detection can be exercised without build-tools.
    """
    with zipfile.ZipFile(path, "w") as archive:
        archive.writestr("classes.dex", payload)
        for abi in abis:
            archive.writestr(f"lib/{abi}/libmpv.so", b"\x7fELF-synthetic")
    if signed:
        with path.open("ab") as handle:
            handle.write(v2_block(certificate or b"synthetic-certificate"))
    return path


def run_report(tmp, apks, aapt2, apksigner, *extra):
    return run_report_env(tmp, apks, aapt2, apksigner, None, *extra)


def run_report_env(tmp, apks, aapt2, apksigner, env, *extra):
    out = Path(tmp) / "report.json"
    result = subprocess.run(
        [
            sys.executable, str(SCRIPT),
            "--aapt2", str(aapt2),
            "--apksigner", str(apksigner),
            "--emit-json", str(out),
            *extra,
            *[str(apk) for apk in apks],
        ],
        capture_output=True, text=True, check=False, env=env,
    )
    report = json.loads(out.read_text(encoding="utf-8")) if out.is_file() else {}
    return result, report


def test_reports_values_from_the_apk_not_the_config():
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        aapt2, apksigner = write_shims(tmp)
        apk = make_apk(tmp / "app.apk")
        result, report = run_report(tmp, [apk], aapt2, apksigner)
        check("report exits 0", result.returncode == 0, result.stdout + result.stderr)
        apk_record = report["apks"][0]
        check("package read from badging", apk_record.get("package") == "com.streambridge.app")
        check("version code read from badging", apk_record.get("version_code") == TREE_CODE)
        check("version name read from badging", apk_record.get("version_name") == TREE_NAME)
        check("abi read from badging", apk_record.get("abis") == "arm64-v8a")


def test_sha256_is_the_file_digest():
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        aapt2, apksigner = write_shims(tmp)
        apk = make_apk(tmp / "app.apk")
        result, report = run_report(tmp, [apk], aapt2, apksigner)
        expected = __import__("hashlib").sha256(apk.read_bytes()).hexdigest()
        check(
            "sha256 matches an independent hash of the file",
            report["apks"][0]["sha256"] == expected,
            f"{report['apks'][0]['sha256']} != {expected}",
        )
        check("size matches the file", int(report["apks"][0]["size_bytes"]) == apk.stat().st_size)


def test_debug_signed_is_distinguished_from_custom_signing():
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        aapt2, apksigner = write_shims(tmp)
        debug_apk = make_apk(tmp / "debug.apk")
        _, report = run_report(tmp, [debug_apk], aapt2, apksigner)
        check("android debug DN classified as debug-signed",
              report["apks"][0]["signing"] == "debug-signed", report["apks"][0]["signing"])

        aapt2, apksigner = write_shims(
            tmp, dn="CN=StreamBridge Release,O=StreamBridge,C=IN", digest="bb" * 32
        )
        custom_apk = make_apk(
            tmp / "custom.apk", payload=b"other",
            certificate=b"CN=Streambridge Release,O=Streambridge",
        )
        _, report = run_report(tmp, [custom_apk], aapt2, apksigner)
        check("non-debug DN classified as custom-signed",
              report["apks"][0]["signing"] == "custom-signed", report["apks"][0]["signing"])


def test_version_mismatch_fails_the_step():
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        # The APK says 0.1.19 while streambridge.version.properties says the tree version.
        aapt2, apksigner = write_shims(tmp, name="0.1.19", code="119")
        apk = make_apk(tmp / "stale.apk")
        result, _ = run_report(
            tmp, [apk], aapt2, apksigner, "--version-file", str(VERSION_PROPERTIES),
            "--expect-package", "com.streambridge.app",
        )
        check("a stale version fails the step", result.returncode == 1, result.stdout)
        check("the mismatch names both values",
              "0.1.19" in result.stdout and TREE_NAME in result.stdout, result.stdout)


def test_matching_version_passes():
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        aapt2, apksigner = write_shims(tmp)
        apk = make_apk(tmp / "app.apk")
        result, _ = run_report(
            tmp, [apk], aapt2, apksigner, "--version-file", str(VERSION_PROPERTIES),
            "--expect-package", "com.streambridge.app",
        )
        check("matching version and package pass", result.returncode == 0, result.stdout)


def test_wrong_package_fails_the_step():
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        aapt2, apksigner = write_shims(tmp)
        apk = make_apk(tmp / "app.apk")
        result, _ = run_report(
            tmp, [apk], aapt2, apksigner, "--expect-package", "com.nuvio.app",
        )
        check("the wrong applicationId fails", result.returncode == 1, result.stdout)


def test_mixed_signing_keys_across_a_set_fail():
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        aapt2, apksigner = write_shims(tmp)
        first = make_apk(tmp / "arm64.apk", abis=("arm64-v8a",), payload=b"one",
                         certificate=b"synthetic-certificate-one")
        second = make_apk(tmp / "x86.apk", abis=("x86",), payload=b"two",
                          certificate=b"synthetic-certificate-one")
        # Same key for both: an installable set.
        same, _ = run_report(tmp, [first, second], aapt2, apksigner)
        check("one key across the set passes", same.returncode == 0, same.stdout)

        # Different key for the second APK: one of the two would refuse to
        # install over the other.
        env = dict(os.environ)
        env["APK_SIGNER_x86_apk"] = "CN=Someone Else,O=Elsewhere"
        env["APK_SIGNER_x86_apk_DIGEST"] = "cc" * 32
        mixed, _ = run_report_env(tmp, [first, second], aapt2, apksigner, env)
        check("mixed signing keys fail the step", mixed.returncode == 1, mixed.stdout)

        # Fingerprints come from the certificates in the APKs themselves, so a
        # silent apksigner still yields a usable key identity.
        third = make_apk(tmp / "diffkey.apk", abis=("x86",), payload=b"three",
                         certificate=b"synthetic-certificate-two")
        _, report = run_report(tmp, [first, third], aapt2, apksigner)
        keys = {record.get("key_sha256") for record in report["apks"]}
        check("key fingerprints are read from the signing block",
              len(keys) == 2 and all(keys), keys)


def test_a_signed_apk_with_unparsed_key_is_not_called_unsigned():
    """Build-tools printed a DN this parser does not recognise.

    CI hit exactly this: apksigner exited 0 for all eight APKs (the signature is
    valid) while the DN line did not match the expected format. Reporting those
    as "no signing certificate" contradicted the tool that just verified them.
    """
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        aapt2, apksigner = write_shims(tmp, dn="O=Streambridge,CN=Unusual Format")
        # Remove the DN and digest lines entirely: worst case for the parser.
        apksigner.write_text(
            apksigner.read_text(encoding="utf-8").replace(
                'print("Signer #1 certificate DN: " + dn)', 'pass'
            ).replace('print("Signer #1 certificate SHA-256 digest: " + digest)', 'pass'),
            encoding="utf-8",
        )
        apk = make_apk(tmp / "app.apk")
        result, report = run_report(tmp, [apk], aapt2, apksigner, "--explain-signing")
        record = report["apks"][0]
        check("verified signature is not reported as unsigned",
              record["signing"] != "unsigned", record["signing"])
        check("the step does not fail for an unparsed key", result.returncode == 0, result.stdout)
        check("the signing identity falls back to the certificate fingerprint",
              record["signing"] in {"signed", "custom-signed"}, record["signing"])
        check("a key fingerprint is still available", bool(record.get("key_sha256")))
        check("apksigner output is explained when asked",
              "::notice::apksigner" in result.stdout, result.stdout)


def test_an_unsigned_apk_is_rejected():
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        aapt2 = tmp / "aapt2"
        write_shims(tmp)
        aapt2 = tmp / "aapt2"
        # apksigner refuses the signature and no v1/v2 evidence exists.
        apksigner = tmp / "apksigner"
        apksigner.write_text(
            "#!/bin/sh\necho 'DOES NOT VERIFY'\nexit 1\n", encoding="utf-8"
        )
        apk = make_apk(tmp / "app.apk", signed=False)
        result, report = run_report(tmp, [apk], aapt2, apksigner)
        check("an unsigned APK is classified as unsigned",
              report["apks"][0]["signing"] == "unsigned", report["apks"][0]["signing"])
        check("an unsigned APK fails the step", result.returncode == 1, result.stdout)


def test_annotations_never_exceed_the_per_step_budget():
    """GitHub keeps 10 annotations per step; the 11th and later are dropped.

    A real run lost every checksum because ten diagnostic notices outranked them.
    The writer must therefore emit no more than ten notices and keep the rest on
    stdout, so the checksums always survive.
    """
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        aapt2, apksigner = write_shims(tmp)
        apks = [
            make_apk(tmp / f"abi{i}.apk", abis=("arm64-v8a",), payload=str(i).encode(),
                     certificate=f"cert-{i}".encode())
            for i in range(12)
        ]
        result, _ = run_report(tmp, apks, aapt2, apksigner, "--notice")
        notices = [line for line in result.stdout.splitlines() if line.startswith("::notice::")]
        check("no more than ten notices are emitted", len(notices) <= 10, len(notices))
        check("the overflow is still printed",
              result.stdout.strip() != "" and "annotation budget reached" in result.stdout
              or len(apks) <= 10)
        check("every sha256 appears somewhere in the output",
              all(record["sha256"] in result.stdout for record in
                  __import__("json").loads(
                      (tmp / "report.json").read_text(encoding="utf-8"))["apks"]))


def test_v3_only_signing_block_is_still_read():
    """CI's APKs verify with v3 only; v3 carries certificates like v2 does."""
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        aapt2, apksigner = write_shims(tmp)
        apk = make_apk(tmp / "app.apk", certificate=b"v3-only-certificate")
        # Rewrite the block with the v3 pair id instead of v2.
        data = apk.read_bytes()
        data = data[: data.rfind(SIG_BLOCK_MAGIC) - 8]
        apk.write_bytes(data + v2_block(b"v3-only-certificate", scheme_id=0xF05368C0))
        result, report = run_report(tmp, [apk], aapt2, apksigner)
        record = report["apks"][0]
        check("a v3-only block yields a key fingerprint", bool(record.get("key_sha256")),
              record.get("key_sha256"))
        check("a v3-only build is not failed", result.returncode == 0, result.stdout)


def test_missing_apk_fails_instead_of_reporting_nothing():
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        aapt2, apksigner = write_shims(tmp)
        result, _ = run_report(tmp, [tmp / "does-not-exist.apk"], aapt2, apksigner)
        check("a missing APK fails the step", result.returncode == 1, result.stdout)


def test_without_tools_it_still_hashes_and_warns():
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        apk = make_apk(tmp / "app.apk", abis=("arm64-v8a", "x86_64"))
        result, report = run_report(
            tmp, [apk], Path(tmp) / "no-aapt2", Path(tmp) / "no-apksigner",
        )
        check("sha256 is still reported", len(report["apks"][0]["sha256"]) == 64)
        check("abis fall back to the zip layout",
              report["apks"][0].get("abis") == "arm64-v8a x86_64",
              report["apks"][0].get("abis"))
        # apksigner missing: the file's own signing block still proves it is
        # signed, so the report degrades to "signed with unknown key" instead of
        # inventing an unsigned verdict.
        check("signing evidence from the file is used when apksigner is absent",
              report["apks"][0].get("signing") == "signed-unverified",
              report["apks"][0].get("signing"))
        check("the file's signing block is detected",
              report["apks"][0].get("signing_block") == "true")
        check("an unverifiable signature fails the step", result.returncode == 1, result.stdout)


def test_annotations_are_published_when_requested():
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        aapt2, apksigner = write_shims(tmp)
        apk = make_apk(tmp / "app.apk")
        result, _ = run_report(tmp, [apk], aapt2, apksigner, "--notice")
        check("a notice line carries the sha256",
              "::notice::" in result.stdout and "sha256=" in result.stdout, result.stdout)


def main():
    tests = [v for k, v in sorted(globals().items()) if k.startswith("test_") and callable(v)]
    for test in tests:
        print(f"\n{test.__name__}")
        test()
    print()
    if failures:
        print(f"{len(failures)} check(s) failed")
        return 1
    print(f"All {len(tests)} APK identity report tests passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
