#!/usr/bin/env python3
"""Keep composeApp/src/commonTest compilable for Kotlin/Native.

`commonTest` is compiled by :composeApp:check on the JVM **and** by the iOS
simulator test job, which targets Kotlin/Native. The Kotlin standard library for
Native has no `java.*` package, so any use of `java.io.File`, `java.nio`,
`System.currentTimeMillis()` and friends compiles for Android and then fails the
iOS job at compile time with `Unresolved reference 'java'`.

That is not hypothetical: a test added for PublicMetaDB read a source file with
`java.io.File` to assert on its text. Android CI stayed green; the iOS simulator
job failed with six unresolved references. The compile error is remote, slow, and
easy to misread as an Xcode or signing problem, which is why a cheap local guard
is worth having.

This checks source text only -- it cannot catch every JVM-only API, and it does
not replace the iOS simulator job. It catches the specific, already-happened
class of mistake early and locally.
"""

import re
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
COMMON_TEST = REPO / "composeApp/src/commonTest"

# JVM-only references that are invalid on Kotlin/Native.
FORBIDDEN = [
    (re.compile(r"\bjava\.(io|nio|net|util|time|lang)\b"), "java.* is JVM-only"),
    (re.compile(r"\bjavaClass\b"), "javaClass is JVM-only"),
    (re.compile(r"\bSystem\.currentTimeMillis\b"), "System.* is JVM-only on Native"),
    (re.compile(r"\bSystem\.getenv\b"), "System.* is JVM-only on Native"),
    (re.compile(r"\bClassLoader\b"), "ClassLoader is JVM-only"),
]

failures = []


def check(name, condition, detail=""):
    if condition:
        print(f"  ok   {name}")
    else:
        print(f"  FAIL {name}" + (f": {detail}" if detail else ""))
        failures.append(name)


def strip_comments(text):
    """Drop /* */ blocks and // line comments so prose about java.io is allowed."""
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.S)
    text = re.sub(r"//[^\n]*", "", text)
    return text


def strip_strings(text):
    """Blank out string/char literals, preserving line numbers.

    A reference inside a string is data, not a call: this codebase legitimately
    carries JVM type names such as "java.lang.NoClassDefFoundError" when it
    classifies a runtime failure. Only real references matter here.
    """
    def blank(match):
        return re.sub(r"[^\n]", " ", match.group(0))

    text = re.sub(r'""".*?"""', blank, text, flags=re.S)
    text = re.sub(r'"(?:\\.|[^"\\])*"', blank, text)
    text = re.sub(r"'(?:\\.|[^'\\])*'", blank, text)
    return text


def main():
    check("commonTest exists", COMMON_TEST.is_dir(), str(COMMON_TEST))
    if not COMMON_TEST.is_dir():
        return 1

    files = sorted(COMMON_TEST.rglob("*.kt"))
    check("commonTest contains sources", bool(files), f"{len(files)} files")

    offenders = []
    for path in files:
        code = strip_strings(strip_comments(path.read_text(encoding="utf-8")))
        for pattern, reason in FORBIDDEN:
            for match in pattern.finditer(code):
                # Report the line, never the whole file.
                line_no = code[: match.start()].count("\n") + 1
                offenders.append(f"{path.relative_to(REPO)}:{line_no} uses {match.group(0)} ({reason})")

    check(
        "commonTest uses no JVM-only APIs",
        not offenders,
        "these compile on Android but break the Kotlin/Native build:\n    "
        + "\n    ".join(offenders[:10]),
    )

    if failures:
        print(f"\n{len(failures)} check(s) failed")
        return 1
    print(f"\ncommonTest portability checks passed ({len(files)} files)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
