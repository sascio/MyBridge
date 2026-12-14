#!/usr/bin/env python3
"""Prove a packaged APK carries no PublicMetaDB API key.

PublicMetaDB is the one integration with no build-time credential: the Bearer
token a user pastes in Settings is the credential, and it lives in AES/GCM
AndroidKeyStore storage per profile. `.github/apk-credential-inspect.py` inspects
the `IntegrationCredentialBuildConfig` map, and PublicMetaDB is absent from that
map by design -- so a clean report there says nothing about this provider.

What this asserts, on the packaged APK
-------------------------------------
  1. No string in the APK is one of the names under which a PublicMetaDB key
     could enter the build-time credential channel (`publicmetadb_api_key` and
     the two obvious spellings). This is the real gate.
     `composeApp/build.gradle.kts` generates that map from a fixed list of nine
     `CredentialKey` storage ids and fails the build unless the emitted keys
     equal them exactly, so a key can only be compiled in by adding an entry —
     and it would have to be called one of these. Matching is exact rather than
     substring because ~34 resource names contain "publicmetadb"
     (`settings_publicmetadb_connected_as`), all harmless.

     Checked against the whole string pool rather than the parsed map on
     purpose: `apk-credential-inspect.py` recovers the map by looking for
     *known* CredentialKey names, so a newly added PublicMetaDB entry is
     invisible to it by construction.

  2. The persistence identity the runtime reads back is present in *some* dex
     (`nuvio_publicmetadb_auth`, `com.nuvio.media.publicmetadb.credentials.v1`),
     as is the public base URL. A build that dropped storage would still accept
     a key on the settings screen and then lose it, which looks identical to a
     correct one until the user restarts.

Why there is no "scan for a key-shaped string" gate
--------------------------------------------------
That was the first version of this script, and a real release APK refuted it: an
R8-minified binary is full of 24-36 character mixed-alphabet literals -- mangled
class names, hex digests, resource ids -- and they are indistinguishable from an
opaque token by shape. It reported eight candidates in `classes.dex` of a
shipping APK, none of them a key. A gate that fails on every build teaches
people to ignore it. `--list-shape-candidates` still prints the count, counted
across all dex files and masked, explicitly as an observation and not a verdict:
the absence of a hardcoded key cannot be established by string shape alone.

Usage:
    apk-no-publicmetadb-key.py app.apk [more.apk ...]
    apk-no-publicmetadb-key.py --dex-file classes.dex   # for the tests
"""

from __future__ import annotations

import argparse
import importlib.util
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
INSPECTOR = HERE / "apk-credential-inspect.py"

# Persistence identity the runtime depends on; present in whichever dex holds
# PublicMetaDbPlatform.android.kt, so it is aggregated rather than required per dex.
REQUIRED_STRINGS = (
    "nuvio_publicmetadb_auth",
    "com.nuvio.media.publicmetadb.credentials.v1",
)

# Public and required: a build without it ships the provider without a backend.
PUBLIC_URL = "https://publicmetadb.com"

# Names under which a PublicMetaDB key would enter the build-time credential
# channel. There is no such channel today: composeApp/build.gradle.kts generates
# IntegrationCredentialBuildConfig from nine fixed CredentialKey storage ids and
# fails the build unless the emitted keys equal them exactly. If someone adds a
# PublicMetaDB entry, it can only appear under one of these names, so an exact
# match is both complete and quiet -- unlike a "contains publicmetadb" test,
# which every resource name (settings_publicmetadb_connected_as) would trip.
FORBIDDEN_MAP_KEYS = (
    "publicmetadb_api_key",
    "publicmetadb_token",
    "publicmetadb_key",
)

CANDIDATE = re.compile(r"^[A-Za-z0-9_-]{24,}$")


def load_inspector():
    spec = importlib.util.spec_from_file_location("apk_credential_inspect", INSPECTOR)
    if spec is None or spec.loader is None:
        raise SystemExit(f"::error::cannot load {INSPECTOR}")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def shape_candidates(strings: set[str]) -> list[str]:
    out = []
    for text in strings:
        if not CANDIDATE.match(text):
            continue
        if text.startswith(("http://", "https://", "com.", "android.")):
            continue
        if any(ch.isdigit() for ch in text) and any(ch.isalpha() for ch in text):
            out.append(text)
    return out


def masked(text: str) -> str:
    """Describe a match without reproducing it."""
    return f"len={len(text)} first={text[0]!r} last={text[-1]!r}"


def check_image(module, sources: list[tuple[str, bytes]], list_candidates: bool) -> list[str]:
    """Inspect every dex in one APK as a single image."""
    failures: list[str] = []
    pool: set[str] = set()
    map_keys: list[str] = []
    readable = 0

    for name, data in sources:
        try:
            pool.update(module.dex_strings(data))
            _, _, literals = module.Dex(data).credential_map_literals()
        except Exception as error:  # noqa: BLE001 - a bad dex must fail loudly, not crash
            failures.append(f"{name}: not a readable dex ({error})")
            continue
        readable += 1
        map_keys.extend(literals)

    if readable == 0:
        return failures + ["no readable dex in the image"]

    # 1. No build-time credential channel for PublicMetaDB.
    offenders = sorted(k for k in FORBIDDEN_MAP_KEYS if k in pool)
    for key in offenders:
        failures.append(
            f"build-time credential channel for PublicMetaDB ({key!r}): a key "
            "could be compiled into the APK instead of being entered at runtime"
        )

    # 2. The runtime can still read back what it saves.
    for required in REQUIRED_STRINGS:
        if required not in pool:
            failures.append(f"missing persistence identity {required!r}")
    if PUBLIC_URL not in pool:
        failures.append(f"missing public base URL {PUBLIC_URL!r}")

    print(
        f"{len(sources)} dex ({readable} readable): strings={len(pool)} "
        f"credential_map_entries={len(map_keys)} "
        f"publicmetadb_channel_keys={len(offenders)} "
        f"persistence_ids={'yes' if all(r in pool for r in REQUIRED_STRINGS) else 'no'}"
    )

    if list_candidates:
        candidates = shape_candidates(pool)
        print(
            f"  observation: {len(candidates)} key-shaped literal(s), e.g. "
            + ", ".join(masked(c) for c in candidates[:5])
            + " -- R8 mangling and digests look the same; not evidence."
        )
    return failures


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apks", nargs="*", type=Path)
    parser.add_argument("--dex-file", type=Path)
    parser.add_argument("--notice", action="store_true")
    parser.add_argument(
        "--print-ci-build",
        action="store_true",
        help=(
            "print the CI build stamp compiled into the APK, so an installed "
            "artifact can be matched to the run that produced it"
        ),
    )
    parser.add_argument(
        "--list-shape-candidates",
        action="store_true",
        help="print a masked count of key-shaped literals (observation only)",
    )
    args = parser.parse_args(argv)

    module = load_inspector()

    images: list[tuple[str, list[tuple[str, bytes]]]] = []
    if args.dex_file:
        images.append((args.dex_file.name, [(args.dex_file.name, args.dex_file.read_bytes())]))
    for apk in args.apks:
        images.append((apk.name, module.iter_dex(apk)))
    if not images:
        print("::error::nothing to inspect", file=sys.stderr)
        return 1

    if args.print_ci_build:
        # The stamp is a CI-only identifier (short sha + run id), never a
        # credential, so printing it is safe and is the point: it is what lets a
        # device screenshot be matched to a run. Absence is reported, not failed
        # -- release builds carry no stamp by design.
        for label, sources in images:
            found = set()
            for name, data in sources:
                try:
                    found.update(
                        text for text in module.dex_strings(data)
                        if re.fullmatch(r"[0-9a-f]{7}-run\d+", text)
                    )
                except Exception:  # noqa: BLE001 - unreadable dex is reported elsewhere
                    continue
            stamp = ", ".join(sorted(found)) if found else "(none: not a stamped CI build)"
            print(f"{label}: ci_build={stamp}")
            # Annotations survive where logs may not (a log download needs the
            # actions results blob store; the annotations API does not), so the
            # identity of the built APK stays readable from the run itself.
            if args.notice:
                print(f"::notice::{label}: ci_build={stamp}")

    failures: list[str] = []
    for label, sources in images:
        print(f"{label}:")
        for failure in check_image(module, sources, args.list_shape_candidates):
            failures.append(f"{label}: {failure}")

    for failure in failures:
        print(f"::error::{failure}")
    if args.notice and not failures:
        print(f"::notice::no build-time PublicMetaDB credential channel in {len(images)} apk(s)")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
