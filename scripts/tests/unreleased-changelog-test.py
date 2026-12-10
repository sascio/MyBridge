#!/usr/bin/env python3
"""Keep docs/CHANGELOG-UNRELEASED.md usable for the next release.

This repo has twice shipped a note that a fix was "verified" when only a build had
been checked. The changelog is what release notes get assembled from, so two
failure modes are worth a cheap guard:

  1. the file disappearing (or being emptied) between now and the release, and
  2. the file claiming device verification that did not happen.

(2) is checked as: if the file says testing is confirmed, it must not also still
contain unchecked checklist markers. This cannot know whether a human really
tested; it only stops the self-contradictory version of the claim.
"""

import re
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
CHANGELOG = REPO / "docs" / "CHANGELOG-UNRELEASED.md"

failures = []


def check(name, condition, detail=""):
    if condition:
        print(f"  ok   {name}")
    else:
        print(f"  FAIL {name}" + (f": {detail}" if detail else ""))
        failures.append(name)


def main():
    check("the unreleased changelog exists", CHANGELOG.is_file(), str(CHANGELOG))
    if not CHANGELOG.is_file():
        return 1

    text = CHANGELOG.read_text(encoding="utf-8")
    check("it is not empty", len(text.strip()) > 500, f"{len(text.strip())} bytes")
    check(
        "it tells future work to append here",
        "keep adding to this file" in text.lower(),
        "the banner that keeps the file authoritative",
    )
    check(
        "it is marked unreleased",
        "unreleased" in text.lower(),
        "must not read as a published release",
    )

    # Topic coverage, so a rewrite cannot silently drop a merged area.
    expected = {
        "tracking credential injection": r"credential injection",
        "trakt pkce": r"pkce",
        "anilist / wetrakr": r"wetrakr",
        "publicmetadb": r"publicmetadb",
        "encrypted storage / isolation": r"profile isolation|isolat",
        "settings structure": r"settings structure|integration credentials",
        "android build verification": r"android build verification",
        "ci build stamp": r"build stamp",
    }
    lowered = text.lower()
    for label, pattern in expected.items():
        check(f"covers {label}", re.search(pattern, lowered) is not None)

    # No self-contradiction. Without this, a later edit can flip the status line to
    # "confirmed" while the Device-testing section still says nothing is verified --
    # exactly the kind of claim this repo has had to retract twice.
    claims_confirmed = re.search(
        r"device testing[:*\s]*(is\s+)?(confirmed|passed|verified)\b(?!\.?\s*(not|un))",
        lowered,
    ) is not None
    still_outstanding = re.search(
        r"not (yet )?(confirmed|verified|run)|outstanding|unverified", lowered
    ) is not None
    if claims_confirmed:
        check(
            "a device-testing claim is not contradicted by the same file",
            not still_outstanding,
            "the status line claims confirmation while the file still lists testing as outstanding",
        )
    else:
        check("it does not overclaim device testing", True)

    # Internal notes only: no external project, repository or author names.
    # This file feeds release notes, which are StreamBridge's alone.
    forbidden = re.findall(
        r"luqman\w*|nuvio\w*|\benhanced\b|\bupstream\b|github\.com/\w+/\w+",
        lowered,
    )
    check(
        "it names no external project",
        not forbidden,
        f"found {sorted(set(forbidden))} -- release notes must not reference other projects",
    )

    check(
        "it records that no release was published",
        "no release" in lowered or "not published" in lowered or "no tag" in lowered,
        "the changelog must not imply a published artifact",
    )

    if failures:
        print(f"\n{len(failures)} check(s) failed")
        return 1
    print("\nunreleased changelog checks passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
