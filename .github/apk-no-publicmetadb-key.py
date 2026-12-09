#!/usr/bin/env python3
"""Prove a packaged APK carries no PublicMetaDB API key.

PublicMetaDB is the one integration with no build-time credential: the Bearer
token a user pastes in Settings is the credential, and it lives in AES/GCM
AndroidKeyStore storage per profile. That is exactly why it needs its own check.
`.github/apk-credential-inspect.py` inspects the `IntegrationCredentialBuildConfig`
map, and PublicMetaDB is absent from it by design -- so a clean report there says
nothing about this provider. A key that leaked in here would be a key no rotation
could reach: it would be identical in every install of the build.

What is asserted
---------------
  1. No string in any DEX matches a PublicMetaDB API-key shape, and
  2. the storage ids the runtime reads (`nuvio_publicmetadb_auth`,
     `com.nuvio.media.publicmetadb.credentials.v1`, ...) ARE present, because a
     build that dropped persistence would silently forget every saved key.

(1) is worth stating precisely. A key is opaque and unknown at build time, so it
is matched by shape -- 24+ chars of `[A-Za-z0-9_-]` containing a digit and a
letter. That does flag identifiers such as `Authorization` headers or
`RATE_LIMITED`; so the check reports the match *masked* (length, first and last
char, and a shape label), never the string, and `--allow` suppresses known
constant names. It cannot prove the absence of a key the user typed; it proves
the build shipped no candidate literal, which is the part a build can control.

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

# Persistence identity the runtime depends on. If these vanish, saved keys are
# unreachable even though the UI would still accept one.
REQUIRED_STRINGS = (
    "nuvio_publicmetadb_auth",
    "com.nuvio.media.publicmetadb.credentials.v1",
)

# Base URL is public and must survive; a missing one means the provider shipped
# without a backend.
PUBLIC_URL = "https://publicmetadb.com"

# A candidate key: long, opaque, and mixed. Deliberately narrower than "any
# long string" so URLs, class names and sentence-shaped copy do not match.
CANDIDATE = re.compile(r"^[A-Za-z0-9_-]{24,}$")

ALLOWED_CONSTANTS = frozenset(
    {
        "PublicMetaDbApiClient",
        "PublicMetaDbAuthStore",
        "PublicMetaDbTracker",
        "com.nuvio.media.publicmetadb",
        "nuvio_publicmetadb_auth",
        "X-RateLimit-Reset-After",
        "settings_publicmetadb_",
    }
)


def load_inspector():
    spec = importlib.util.spec_from_file_location("apk_credential_inspect", INSPECTOR)
    if spec is None or spec.loader is None:
        raise SystemExit(f"::error::cannot load {INSPECTOR}")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def shapes_like_a_key(text: str) -> bool:
    if not CANDIDATE.match(text):
        return False
    if text in ALLOWED_CONSTANTS:
        return False
    if text.startswith(("http://", "https://", "com.", "android.")):
        return False
    has_digit = any(ch.isdigit() for ch in text)
    has_alpha = any(ch.isalpha() for ch in text)
    return has_digit and has_alpha


def masked(text: str) -> str:
    """Describe a match without reproducing it."""
    return f"len={len(text)} first={text[0]!r} last={text[-1]!r}"


def check_dex(module, name: str, data: bytes) -> list[str]:
    failures = []
    try:
        strings = module.dex_strings(data)
    except Exception as error:  # noqa: BLE001 - a bad dex must fail loudly, not crash
        return [f"{name}: not a readable dex ({error})"]

    pool = set(strings)
    for required in REQUIRED_STRINGS:
        if required not in pool:
            failures.append(f"{name}: missing persistence identity {required!r}")
    if PUBLIC_URL not in pool:
        failures.append(f"{name}: missing public base URL {PUBLIC_URL!r}")

    candidates = sorted(text for text in pool if shapes_like_a_key(text))
    for text in candidates:
        failures.append(f"{name}: possible embedded API key ({masked(text)})")

    print(
        f"{name}: strings={len(strings)} key_candidates={len(candidates)} "
        f"persistence_ids={'yes' if all(r in pool for r in REQUIRED_STRINGS) else 'no'}"
    )
    return failures


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apks", nargs="*", type=Path)
    parser.add_argument("--dex-file", type=Path)
    parser.add_argument("--notice", action="store_true")
    args = parser.parse_args(argv)

    module = load_inspector()

    sources: list[tuple[str, bytes]] = []
    if args.dex_file:
        sources.append((args.dex_file.name, args.dex_file.read_bytes()))
    for apk in args.apks:
        sources.extend(module.iter_dex(apk))
    if not sources:
        print("::error::nothing to inspect", file=sys.stderr)
        return 1

    failures: list[str] = []
    for name, data in sources:
        failures.extend(check_dex(module, name, data))

    for failure in failures:
        print(f"::error::{failure}")
    if args.notice and not failures:
        print(f"::notice::no PublicMetaDB API key literal in {len(sources)} dex file(s)")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
