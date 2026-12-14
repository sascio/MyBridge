#!/usr/bin/env python3
"""Prove the Android build job receives, decodes and applies tracking credentials.

The defect these tests exist for: the `build` job in .github/workflows/build.yml
never materialised `local.properties`, so Trakt/Simkl/MDBList compiled as empty
strings. CI stayed green and the APK shipped showing "Trakt is not configured",
"Missing SIMKL_CLIENT_ID" and "MDBList connection is unavailable in this build".

Each test pins one property of the fix:

  1. the job is wired to the secret at all,
  2. the decode step runs before any Gradle task can compile credentials in,
  3. the required properties reach the build, and TRACT's secret is not required,
  4. a missing secret fails the job instead of producing a silent bad APK,
  5. values are never printed,
  6. neither the secret nor local.properties can reach an artifact.

The behavioural tests run the real decode script with synthetic values. Only
synthetic values are ever used here, and every assertion checks that those
synthetic values do NOT appear in output.
"""
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
WORKFLOW = REPO / ".github/workflows/build.yml"
RELEASE_WORKFLOW = REPO / ".github/workflows/release-draft.yml"
SCRIPT = REPO / ".github/scripts/materialize-tracking-properties.sh"

# Synthetic, deliberately not credential-shaped. If any of these appear in output
# the script is printing values.
SYNTHETIC = {
    "TRAKT_CLIENT_ID": "synth-trakt-id-value-111",
    "SIMKL_CLIENT_ID": "synth-simkl-id-value-222",
    "MDBLIST_CLIENT_ID": "synth-mdblist-id-value-333",
}

failures = []


def check(name, condition, detail=""):
    if condition:
        print(f"  ok   {name}")
    else:
        print(f"  FAIL {name}" + (f": {detail}" if detail else ""))
        failures.append(name)


def run_decode(props, optional=False, secret=None):
    """Run the real script in a temp cwd. Returns (exit, stdout, summary, files)."""
    with tempfile.TemporaryDirectory() as tmp:
        tmpdir = Path(tmp)
        env = dict(os.environ)
        env.pop("NUVIO_LOCAL_PROPERTIES_BASE64", None)
        summary = tmpdir / "summary.md"
        summary.write_text("")
        env["GITHUB_STEP_SUMMARY"] = str(summary)
        if secret is not None:
            env["NUVIO_LOCAL_PROPERTIES_BASE64"] = secret
        elif props is not None:
            import base64
            body = "".join(f"{k}={v}\n" for k, v in props.items())
            env["NUVIO_LOCAL_PROPERTIES_BASE64"] = base64.b64encode(body.encode()).decode()
        cmd = ["bash", str(SCRIPT)]
        if optional:
            cmd.append("--optional")
        result = subprocess.run(cmd, cwd=tmpdir, env=env, capture_output=True, text=True)
        written = (tmpdir / "local.properties")
        return (
            result.returncode,
            result.stdout + result.stderr,
            summary.read_text(),
            written.read_text() if written.exists() else None,
        )


# --- 1. workflow wiring -----------------------------------------------------

def test_build_job_is_wired_to_the_secret():
    text = WORKFLOW.read_text()
    check(
        "build job passes NUVIO_LOCAL_PROPERTIES_BASE64 to a step",
        "NUVIO_LOCAL_PROPERTIES_BASE64: ${{ secrets.NUVIO_LOCAL_PROPERTIES_BASE64 }}" in text,
    )
    check(
        "the decode step invokes the shared script",
        "materialize-tracking-properties.sh" in text,
    )


def test_decode_runs_before_any_gradle_task():
    text = WORKFLOW.read_text()
    decode = text.find("materialize-tracking-properties.sh")
    # The first Gradle invocation must come after the credentials exist.
    first_gradle = min(
        (i for i in (text.find("./gradlew :composeApp:generateRuntimeConfigs"),
                     text.find("./gradlew :androidApp:assembleFullDebug"),
                     text.find("Run unit tests"))
         if i != -1),
        default=-1,
    )
    check(
        "decode step precedes the first Gradle task",
        decode != -1 and first_gradle != -1 and decode < first_gradle,
        f"decode@{decode} first_gradle@{first_gradle}",
    )


def test_required_properties_are_the_tracking_ids_and_not_a_trakt_secret():
    script = SCRIPT.read_text()
    required = re.search(r"for property_name in ([^;]+); do", script)
    listed = required.group(1).split() if required else []
    check(
        "the script requires exactly the three client ids",
        listed == ["TRAKT_CLIENT_ID", "SIMKL_CLIENT_ID", "MDBLIST_CLIENT_ID"],
        str(listed),
    )
    check(
        "TRAKT_CLIENT_SECRET is never required",
        "TRAKT_CLIENT_SECRET" not in listed,
    )
    # It may still be *reported*; it must not gate.
    # It may still be *reported* (informational row); it must not gate. Match the
    # rendered text loosely because the summary row escapes its backticks.
    check(
        "an optional Trakt secret is reported without gating",
        re.search(r"TRAKT_CLIENT_SECRET.*?\(optional, legacy\)", script) is not None,
    )


# --- 2. behaviour: success path --------------------------------------------

def test_valid_secret_produces_a_usable_properties_file():
    code, out, summary, written = run_decode(SYNTHETIC)
    check("valid secret exits 0", code == 0, out[:200])
    check("local.properties written", written is not None)
    if written:
        for name, value in SYNTHETIC.items():
            check(f"{name} present with its value", f"{name}={value}" in written)


def test_required_properties_reach_the_gradle_property_provider():
    # generateRuntimeConfigs reads local.properties through a Gradle fileContents
    # provider, so the keys must be plain KEY=value lines at the file root.
    _, _, _, written = run_decode(SYNTHETIC)
    if not written:
        check("properties file available", False)
        return
    for name in SYNTHETIC:
        line = next((l for l in written.splitlines() if l.startswith(f"{name}=")), None)
        check(f"{name} is a root-level KEY=value line", line is not None, str(line))


def test_runner_specific_keys_are_stripped():
    props = dict(SYNTHETIC)
    props["sdk.dir"] = "/opt/android-sdk"
    _, _, _, written = run_decode(props)
    check("sdk.dir removed so the file is portable", written is not None and "sdk.dir" not in written)


# --- 3. behaviour: failure paths -------------------------------------------

def test_missing_secret_fails_instead_of_shipping_a_bad_apk():
    code, out, _, written = run_decode(None)
    check("absent secret exits non-zero", code != 0, out[:200])
    check("the failure names the secret", "NUVIO_LOCAL_PROPERTIES_BASE64 is not set" in out)
    check("no local.properties is written", written is None)


def test_invalid_base64_fails_with_a_fix_hint():
    code, out, _, written = run_decode(None, secret="not base64 @@@")
    check("invalid base64 exits non-zero", code != 0)
    check("the hint explains how to re-encode", "base64 -w0 local.properties" in out)
    check("no partial file is consumed", written is None)


def test_a_non_properties_secret_is_rejected():
    import base64
    code, out, _, _ = run_decode(None, secret=base64.b64encode(b"sk_live_whatever").decode())
    check("a single raw value is rejected", code != 0)
    check("the error explains it must be a properties file", "not a local.properties file" in out)


def test_a_missing_required_id_fails_and_names_it():
    code, out, _, _ = run_decode({"SIMKL_CLIENT_ID": "only-simkl"})
    check("partial properties exit non-zero", code != 0)
    check("the missing names are listed", "TRAKT_CLIENT_ID" in out and "MDBLIST_CLIENT_ID" in out)
    check("the reason is about device behaviour", "unconfigured" in out)


def test_optional_mode_warns_but_does_not_fail():
    code, out, _, _ = run_decode(None, optional=True)
    check("--optional exits 0", code == 0)
    check("it still warns", "carries no tracking credentials" in out)


# --- 4. no value ever escapes ----------------------------------------------

def test_values_are_never_printed_or_summarised():
    _, out, summary, written = run_decode(SYNTHETIC)
    for name, value in SYNTHETIC.items():
        check(f"{name} value absent from stdout", value not in out)
        check(f"{name} value absent from the step summary", value not in summary)
    # The summary must still be useful: names and presence only.
    for name in SYNTHETIC:
        check(f"summary names {name}", name in summary)


def test_the_properties_file_never_appears_in_an_artifact_path():
    import yaml
    workflow = yaml.safe_load(WORKFLOW.read_text())
    offenders = []
    for job, cfg in workflow.get("jobs", {}).items():
        for step in cfg.get("steps", []):
            if "upload-artifact" in str(step.get("uses", "")):
                path = str(step.get("with", {}).get("path", ""))
                if "local.properties" in path or path.strip() in {".", "./", "${{ github.workspace }}"}:
                    offenders.append(f"{job}/{step.get('name')}")
    check("no artifact upload includes local.properties or the repo root", not offenders, str(offenders))

    # It must also stay gitignored so it can never be committed.
    ignored = subprocess.run(
        ["git", "check-ignore", "-q", "local.properties"], cwd=REPO
    ).returncode == 0
    check("local.properties is gitignored", ignored)


# --- 5. release parity ------------------------------------------------------

def test_release_workflow_uses_the_same_secret_and_does_not_require_a_trakt_secret():
    text = RELEASE_WORKFLOW.read_text()
    check(
        "release decodes the same secret",
        "NUVIO_LOCAL_PROPERTIES_BASE64: ${{ secrets.NUVIO_LOCAL_PROPERTIES_BASE64 }}" in text,
    )
    required = re.search(r"for property_name in ([^;]+); do", text)
    listed = required.group(1).split() if required else []
    check(
        "release requires the same three client ids",
        listed == ["TRAKT_CLIENT_ID", "SIMKL_CLIENT_ID", "MDBLIST_CLIENT_ID"],
        str(listed),
    )


def test_github_actions_cannot_echo_the_secret():
    # Actions masks secret values, but a value piped through base64 is not masked.
    # The decode script must therefore never cat the decoded file.
    script = SCRIPT.read_text()
    body = "\n".join(l for l in script.splitlines() if not l.strip().startswith("#"))
    check("the decode script never cats local.properties", "cat local.properties" not in body)
    check("the decode script never base64-decodes into the log", "| base64 --decode > /dev" not in body)



# --- 6. propagation gate ----------------------------------------------------

PROPAGATION = REPO / ".github/scripts/verify-tracking-propagation.sh"


def run_propagation(generated: str | None, tmpdir: Path):
    """Run the propagation gate against a synthetic generated config."""
    env = dict(os.environ)
    target = tmpdir / "IntegrationCredentialBuildConfig.kt"
    if generated is not None:
        target.write_text(generated)
    elif target.exists():
        target.unlink()
    result = subprocess.run(
        ["bash", str(PROPAGATION), str(target)], cwd=tmpdir, env=env,
        capture_output=True, text=True,
    )
    return result.returncode, result.stdout + result.stderr


def generated_config(trakt="", secret="", simkl="", mdblist="", anilist="", wetrakr=""):
    """A generated map keyed the way the runtime reads it: CredentialKey.storageId.

    The fixture used to be keyed "TRAKT_CLIENT_ID", matching the generator's old
    output. Both were wrong together: the resolver reads values["trakt_client_id"],
    so this fixture must use storage ids or these tests guard nothing.
    """
    return (
        "object IntegrationCredentialBuildConfig {\n"
        "    val values: Map<String, String> = mapOf(\n"
        f'        "trakt_client_id" to "{trakt}",\n'
        f'        "trakt_client_secret" to "{secret}",\n'
        f'        "simkl_client_id" to "{simkl}",\n'
        f'        "mdblist_client_id" to "{mdblist}",\n'
        f'        "anilist_client_id" to "{anilist}",\n'
        f'        "wetrakr_client_id" to "{wetrakr}",\n'
        "    )\n"
        "}\n"
    )


def test_propagation_gate_passes_when_all_three_reached_the_build():
    with tempfile.TemporaryDirectory() as tmp:
        code, out = run_propagation(
            generated_config("synth-trakt-9f3a", "", "synth-simkl-7c1d", "synth-mdb-5e2b"), Path(tmp)
        )
    check("all three compiled in exits 0", code == 0, out[:300])
    for name in ("TRAKT_CLIENT_ID", "SIMKL_CLIENT_ID", "MDBLIST_CLIENT_ID"):
        check(f"{name} compiled_in=true reported", f"{name} compiled_in=true" in out)


def test_propagation_gate_fails_when_a_value_did_not_reach_the_build():
    # This is exactly the state the reported APK shipped in.
    with tempfile.TemporaryDirectory() as tmp:
        code, out = run_propagation(
            generated_config("synth-trakt-9f3a", "", "synth-simkl-7c1d", ""), Path(tmp)
        )
    check("an empty client id exits non-zero", code != 0)
    check("the empty one is named", "MDBLIST_CLIENT_ID is empty" in out)


def test_propagation_gate_fails_when_the_config_was_never_generated():
    with tempfile.TemporaryDirectory() as tmp:
        code, out = run_propagation(None, Path(tmp))
    check("missing generated file exits non-zero", code != 0)
    check("the error says generateRuntimeConfigs did not run", "generateRuntimeConfigs did not run" in out)


def test_propagation_gate_never_prints_a_value():
    with tempfile.TemporaryDirectory() as tmp:
        _, out = run_propagation(
            generated_config("synth-trakt-9f3a", "synth-secret-0", "synth-simkl-7c1d", "synth-mdb-5e2b"),
            Path(tmp),
        )
    for value in ("synth-trakt-9f3a", "synth-secret-0", "synth-simkl-7c1d", "synth-mdb-5e2b"):
        check(f"{value} not printed", value not in out)
    check("a legacy secret is reported as present", "TRAKT_CLIENT_SECRET compiled_in=true" in out)


def test_the_build_runs_the_propagation_gate():
    text = WORKFLOW.read_text()
    check("build job runs verify-tracking-propagation.sh", "verify-tracking-propagation.sh" in text)
    decode = text.find("materialize-tracking-properties.sh")
    verify = text.find("verify-tracking-propagation.sh")
    assemble = text.find("./gradlew :androidApp:assembleFullDebug")
    check(
        "the gate runs after the build that generates the config",
        decode < verify and assemble < verify,
        f"decode@{decode} assemble@{assemble} verify@{verify}",
    )


# --- 7. optional AniList / WeTrakr ids --------------------------------------

ANILIST_SYNTH = "synth-anilist-1234"
WETRAKR_SYNTH = "synth-wetrakr-abcd"


def test_optional_ids_are_reported_when_present():
    with tempfile.TemporaryDirectory() as tmp:
        code, out = run_propagation(
            generated_config(
                "synth-trakt", "", "synth-simkl", "synth-mdb",
                anilist=ANILIST_SYNTH, wetrakr=WETRAKR_SYNTH,
            ),
            Path(tmp),
        )
    check("all five present exits 0", code == 0, out[:300])
    check("AniList reported in the credential map", "ANILIST_CLIENT_ID in_credential_map=true" in out)
    check("WeTrakr reported in the credential map", "WETRAKR_CLIENT_ID in_credential_map=true" in out)


def test_missing_optional_ids_never_fail_the_build():
    # Both ship a built-in public client id, so their absence must not gate.
    with tempfile.TemporaryDirectory() as tmp:
        code, out = run_propagation(
            generated_config("synth-trakt", "", "synth-simkl", "synth-mdb"), Path(tmp)
        )
    check("missing optional ids still exit 0", code == 0, out[:300])
    check("optional absence does not gate", "in_credential_map=false" in out)


def test_a_required_id_still_fails_when_the_optional_ones_are_present():
    # Optional support must not weaken the required gate.
    with tempfile.TemporaryDirectory() as tmp:
        code, out = run_propagation(
            generated_config(
                "synth-trakt", "", "synth-simkl", "",
                anilist=ANILIST_SYNTH, wetrakr=WETRAKR_SYNTH,
            ),
            Path(tmp),
        )
    check("a missing required id still fails", code != 0)
    check("the failing property is named", "MDBLIST_CLIENT_ID is empty" in out)


def test_optional_values_are_never_printed():
    with tempfile.TemporaryDirectory() as tmp:
        _, out = run_propagation(
            generated_config(
                "synth-trakt", "", "synth-simkl", "synth-mdb",
                anilist=ANILIST_SYNTH, wetrakr=WETRAKR_SYNTH,
            ),
            Path(tmp),
        )
    check("AniList value not printed", ANILIST_SYNTH not in out)
    check("WeTrakr value not printed", WETRAKR_SYNTH not in out)


def test_the_decode_script_reports_optional_ids_without_gating():
    script = SCRIPT.read_text()
    required = re.search(r"for property_name in ([^;]+); do", script)
    listed = required.group(1).split() if required else []
    check(
        "the required list is still exactly the three ids",
        listed == ["TRAKT_CLIENT_ID", "SIMKL_CLIENT_ID", "MDBLIST_CLIENT_ID"],
        str(listed),
    )
    # They must be mentioned, but only ever in an optional context.
    check(
        "AniList and WeTrakr are reported as optional",
        "ANILIST_CLIENT_ID WETRAKR_CLIENT_ID" in script and "(optional" in script,
    )
    # The gating loop itself must not contain them: only the block between
    # `missing=()` and the first `done` after it decides what fails the job.
    gate_start = script.find("missing=()")
    gate_end = script.find("done", gate_start)
    gate_block = script[gate_start:gate_end]
    check(
        "neither optional id is added to the missing list",
        "ANILIST" not in gate_block and "WETRAKR" not in gate_block,
        gate_block[:300],
    )


# --- 8. the file AniList/WeTrakr actually read ------------------------------


def overrides_file(anilist="", wetrakr=""):
    return (
        "object TrackingClientOverrides {\n"
        f'    const val ANILIST_CLIENT_ID = "{anilist}"\n'
        f'    const val WETRAKR_CLIENT_ID = "{wetrakr}"\n'
        "}\n"
    )


def run_propagation_with_overrides(generated, overrides, tmpdir):
    gen = tmpdir / "IntegrationCredentialBuildConfig.kt"
    gen.write_text(generated)
    ov = tmpdir / "TrackingClientOverrides.kt"
    if overrides is not None:
        ov.write_text(overrides)
    elif ov.exists():
        ov.unlink()
    result = subprocess.run(
        ["bash", str(PROPAGATION), str(gen), str(ov)],
        cwd=tmpdir, capture_output=True, text=True,
    )
    return result.returncode, result.stdout + result.stderr


BASE = 'object IntegrationCredentialBuildConfig {\n    val values: Map<String, String> = mapOf(\n        "trakt_client_id" to "t", "simkl_client_id" to "s", "mdblist_client_id" to "m",\n    )\n}\n'


def test_overrides_file_is_checked_not_just_the_credential_map():
    # A mismatched constant name passes a check on the credential map but still
    # ships the built-in default, so the overrides file must be read directly.
    with tempfile.TemporaryDirectory() as tmp:
        code, out = run_propagation_with_overrides(
            BASE, overrides_file("987654", "synth-wetrakr-id"), Path(tmp)
        )
    check("overrides present exits 0", code == 0, out[:300])
    check("AniList override reported", "ANILIST_CLIENT_ID override_compiled_in=true" in out)
    check("WeTrakr override reported", "WETRAKR_CLIENT_ID override_compiled_in=true" in out)


def test_empty_overrides_apply_the_builtin_default_without_failing():
    with tempfile.TemporaryDirectory() as tmp:
        code, out = run_propagation_with_overrides(BASE, overrides_file("", ""), Path(tmp))
    check("empty overrides still exit 0", code == 0)
    check("the default fallback is explained", "built-in default applies" in out)


def test_a_missing_overrides_file_warns_but_does_not_fail():
    with tempfile.TemporaryDirectory() as tmp:
        code, out = run_propagation_with_overrides(BASE, None, Path(tmp))
    check("missing overrides file exits 0", code == 0)
    check("it warns instead of failing", "::warning::" in out and "optional" in out)


def test_device_test_artifacts_are_uploaded_with_checksums():
    """A device-testing build is useless if the APKs never leave the runner.

    Uploads were already gated on a passing verification and on CI_VERIFICATION_ONLY,
    which meant a dispatch run with upload_artifacts unticked (the default) built
    the APKs and threw them away. Pin the wiring that makes an installable set
    appear, and pin the checksum/identity step that describes it.
    """
    workflow = WORKFLOW.read_text(encoding="utf-8")
    check("the debug APK artifact is uploaded", "Stream-Bridge-CI-full-debug-APK" in workflow)
    check("the release APK artifact is uploaded",
          "Stream-Bridge-CI-full-release-APK-not-production" in workflow)
    check("the signing status note accompanies the release APKs",
          "signing-status/CI-NOT-PRODUCTION.txt" in workflow)
    check("uploads are gated on the APK verification step",
          "steps.verify_full_apk.outcome == 'success'" in workflow)
    check("checksums and identity are published as annotations",
          "apk-identity-report.py" in workflow and "--notice" in workflow)
    check("the identity report asserts the shipped applicationId",
          "--expect-package com.streambridge.app" in workflow)
    check("the identity report asserts the shipped version",
          "--version-file streambridge.version.properties" in workflow)
    check("the JSON report is retained as an artifact",
          "Stream-Bridge-apk-identity-report" in workflow)
    # The credential gates must still run before any upload in the same job.
    check("credential verification precedes the upload steps",
          workflow.index("verify-tracking-propagation.sh") < workflow.index("Stream-Bridge-CI-full-debug-APK"))


def test_override_values_are_never_printed():
    with tempfile.TemporaryDirectory() as tmp:
        _, out = run_propagation_with_overrides(
            BASE, overrides_file("987654321", "synth-wetrakr-secret-id"), Path(tmp)
        )
    check("AniList override value not printed", "987654321" not in out)
    check("WeTrakr override value not printed", "synth-wetrakr-secret-id" not in out)

def main():
    tests = [v for k, v in sorted(globals().items()) if k.startswith("test_") and callable(v)]
    for test in tests:
        print(f"\n{test.__name__}")
        test()
    print()
    if failures:
        print(f"{len(failures)} check(s) failed")
        return 1
    print(f"All {len(tests)} credential-injection tests passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
