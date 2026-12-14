#!/usr/bin/env python3
"""Prove the PublicMetaDB APK check can tell a leaking build from a clean one.

Two things have to be true of this check, and the first version of it got the
second one wrong:

  * it must fail when a build-time credential channel for PublicMetaDB exists,
    and
  * it must PASS a real release APK. An R8-minified binary is full of 24-36
    character mixed literals (mangled names, digests), so a "key-shaped string"
    heuristic fails every shipping build and proves nothing.

Fixtures are a clean image, an image whose credential map carries a PublicMetaDB
entry, an image with no persistence identity, and an image whose only key-shaped
strings are ordinary identifiers.

No real key appears here; the synthetic entry is obviously fake.
"""

import struct
import subprocess
import sys
import tempfile
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
SCRIPT = REPO / ".github/apk-no-publicmetadb-key.py"

failures = []


def check(name, condition, detail=""):
    if condition:
        print(f"  ok   {name}")
    else:
        print(f"  FAIL {name}" + (f": {detail}" if detail else ""))
        failures.append(name)


def uleb128(value):
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        if value:
            out.append(byte | 0x80)
        else:
            out.append(byte)
            return bytes(out)


def _proven_dex_builder():
    """The builder from apk-credential-inspect-test.py.

    A readable string table is not enough: this check reads the credential map
    out of IntegrationCredentialBuildConfig.<clinit>, so the fixture has to emit
    a real class. That test already builds exactly that shape and is itself
    covered, so reuse it rather than maintain a second, subtly different DEX
    encoder. Reiterating a module runs its main() only under __main__, so import
    it by path.
    """
    import importlib.util

    path = Path(__file__).resolve().parent / "apk-credential-inspect-test.py"
    spec = importlib.util.spec_from_file_location("apk_credential_inspect_test", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module.build_dex


PROVEN_BUILD_DEX = _proven_dex_builder()


def build_dex(map_literals, include_enum=True):
    """A DEX whose credential map holds `map_literals` (key, value, key, ...)."""
    return PROVEN_BUILD_DEX(map_literals, include_enum=include_enum)


def dex_with_strings(extra_strings):
    """A DEX that carries ordinary strings but an empty credential map.

    The class is still emitted so the image is shaped like the app; the extra
    strings ride along in the string table.
    """
    return PROVEN_BUILD_DEX(list(extra_strings), include_enum=True)


PERSISTENCE = [
    "nuvio_publicmetadb_auth",
    "com.nuvio.media.publicmetadb.credentials.v1",
    "https://publicmetadb.com",
]

# The nine ids a clean build's credential map carries. Deliberately no
# "publicmetadb": that is what the check must catch.
CLEAN_MAP_LITERALS = [
    item
    for name in (
        "trakt_client_id", "trakt_client_secret", "trakt_redirect_uri",
        "simkl_client_id", "mdblist_client_id", "mdblist_api_key",
        "anilist_client_id", "wetrakr_client_id", "wetrakr_api_key",
    )
    for item in (name, f"synth-{name}")
]

# Ordinary identifiers a real release APK is full of. None is a credential, and
# none may be reported as one.
ORDINARY = [
    "Bearer ",
    "Authorization",
    "PublicMetaDbApiClient",
    "settings_publicmetadb_connected_as",
    "aB3xK9mQ2pL7vR4tY8nW1zC6",      # mangled-class shape
    "8f14e45fceea167a5a36dedd4bea2543",  # hex digest
]

# A build-time credential entry that would compile a PublicMetaDB key into the
# build.
LEAKING_STRINGS = ["publicmetadb_api_key", "synth-publicmetadb-value"]


def run(map_literals, table_strings=None, label="fixture", extra_args=()):
    """Build one APK: `map_literals` in the credential map, `table_strings` present.

    The two are separate because the check reads the map from
    IntegrationCredentialBuildConfig.<clinit> while the persistence identity is
    just a string the runtime uses, so it may sit anywhere in the image.
    """
    table_strings = table_strings if table_strings is not None else []
    with tempfile.TemporaryDirectory() as tmp:
        path = Path(tmp) / "classes.dex"
        path.write_bytes(build_dex(list(map_literals) + list(table_strings)))
        paths = [path]
        # Positional arguments are APKs, matching how CI invokes this, so wrap
        # the dex files in a zip the way a real package holds them.
        import zipfile

        target = Path(tmp) / f"{label}.apk"
        with zipfile.ZipFile(target, "w") as archive:
            for index, path in enumerate(paths):
                name = "classes.dex" if index == 0 else f"classes{index}.dex"
                archive.write(path, name)
        args = [*extra_args, str(target)]
        return subprocess.run(
            [sys.executable, str(SCRIPT), *args],
            capture_output=True,
            text=True,
        )


def main():
    print("== a clean image passes")
    result = run(CLEAN_MAP_LITERALS, PERSISTENCE, "clean")
    check("clean image exits 0", result.returncode == 0, result.stdout + result.stderr)
    check("clean image confirms persistence ids", "persistence_ids=yes" in result.stdout, result.stdout)
    check(
        "clean image has no PublicMetaDB channel",
        "publicmetadb_channel_keys=0" in result.stdout,
        result.stdout,
    )

    print("== a build-time PublicMetaDB credential fails")
    result = run(CLEAN_MAP_LITERALS, PERSISTENCE + LEAKING_STRINGS, "leaking")
    check("leaking image exits 1", result.returncode == 1, result.stdout + result.stderr)
    check(
        "the credential channel is named",
        "build-time credential channel for PublicMetaDB" in result.stdout,
        result.stdout,
    )

    print("== an image that dropped persistence fails")
    result = run(CLEAN_MAP_LITERALS, [], "nostore")
    check("build without storage exits 1", result.returncode == 1, result.stdout + result.stderr)
    check(
        "the missing identity is named",
        "missing persistence identity" in result.stdout,
        result.stdout,
    )

    print("== resource names containing 'publicmetadb' are not a channel")
    # The app has ~34 of these (settings_publicmetadb_connected_as, ...). A
    # substring test would fail every real build.
    resources = [
        "settings_publicmetadb_connected_as",
        "settings_publicmetadb_api_key_label",
        "library_publicmetadb_title",
        "tracking_source_publicmetadb",
    ]
    result = run(CLEAN_MAP_LITERALS, PERSISTENCE + resources, "resources")
    check(
        "real resource names do not fail the build",
        result.returncode == 0,
        result.stdout + result.stderr,
    )

    print("== ordinary long identifiers are not treated as keys")
    result = run(
        CLEAN_MAP_LITERALS, PERSISTENCE + ORDINARY, "ordinary",
        extra_args=("--list-shape-candidates",),
    )
    check(
        "a mangled-name-shaped literal does not fail the build",
        result.returncode == 0,
        result.stdout + result.stderr,
    )
    check(
        "it is counted as an observation instead",
        "key-shaped literal(s)" in result.stdout and "not evidence" in result.stdout,
        result.stdout,
    )
    check(
        "the observation never echoes a literal",
        "aB3xK9mQ2pL7vR4tY8nW1zC6" not in result.stdout
        and "8f14e45fceea167a5a36dedd4bea2543" not in result.stdout,
        result.stdout,
    )

    print("== persistence may live in any dex of the image, not only classes.dex")
    with tempfile.TemporaryDirectory() as tmp:
        first = Path(tmp) / "a.dex"
        first.write_bytes(build_dex(CLEAN_MAP_LITERALS + ORDINARY))
        second = Path(tmp) / "b.dex"
        # Persistence ids only in the second dex, as a real split puts them in
        # whichever dex holds the platform implementation.
        second.write_bytes(build_dex(PERSISTENCE, include_enum=False))
        apk = Path(tmp) / "split.apk"
        import zipfile

        with zipfile.ZipFile(apk, "w") as archive:
            archive.write(first, "classes.dex")
            archive.write(second, "classes2.dex")
        result = subprocess.run(
            [sys.executable, str(SCRIPT), str(apk)],
            capture_output=True,
            text=True,
        )
    check(
        "a split image passes",
        result.returncode == 0,
        result.stdout + result.stderr,
    )
    check(
        "the split image is aggregated",
        "2 dex (2 readable)" in result.stdout,
        result.stdout,
    )

    print("== a split image that dropped persistence still fails")
    with tempfile.TemporaryDirectory() as tmp:
        first = Path(tmp) / "a.dex"
        first.write_bytes(build_dex(CLEAN_MAP_LITERALS))
        second = Path(tmp) / "b.dex"
        second.write_bytes(build_dex(ORDINARY, include_enum=False))
        apk = Path(tmp) / "split-nostore.apk"
        import zipfile

        with zipfile.ZipFile(apk, "w") as archive:
            archive.write(first, "classes.dex")
            archive.write(second, "classes2.dex")
        result = subprocess.run(
            [sys.executable, str(SCRIPT), str(apk)],
            capture_output=True,
            text=True,
        )
    check(
        "aggregation does not mask a real absence",
        result.returncode == 1,
        result.stdout + result.stderr,
    )

    print("== the CI build stamp is reported, so an APK can be matched to a run")
    # Without this, a CI APK and the published release are indistinguishable on a
    # device: both report 0.1.22 (122).
    result = run(
        CLEAN_MAP_LITERALS,
        PERSISTENCE + ["620e22e-run48234225534"],
        "stamped",
        extra_args=("--print-ci-build",),
    )
    check(
        "the stamp is printed",
        "ci_build=620e22e-run48234225534" in result.stdout,
        result.stdout,
    )
    check(
        "a stamped image still passes the gate",
        result.returncode == 0,
        result.stdout + result.stderr,
    )

    result = run(CLEAN_MAP_LITERALS, PERSISTENCE, "unstamped", extra_args=("--print-ci-build",))
    check(
        "an unstamped image says so rather than failing",
        "not a stamped CI build" in result.stdout and result.returncode == 0,
        result.stdout + result.stderr,
    )

    if failures:
        print(f"\n{len(failures)} check(s) failed")
        return 1
    print("\nall PublicMetaDB APK checks passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
