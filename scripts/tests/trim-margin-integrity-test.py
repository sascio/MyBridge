#!/usr/bin/env python3
"""Guard generated-source heredocs in the Gradle Kotlin DSL.

A generated source file is only as good as the text it interpolates into. While
removing the temporary CI build stamp, one line was deleted from the
``AppVersionConfig`` heredoc in ``composeApp/build.gradle.kts`` together with its
newline, which welded the closing brace onto the last constant:

    const val NUVIO_UPSTREAM_COMMIT = "..."                |}

The Gradle Kotlin DSL file itself still compiled -- the heredoc is a plain
string -- so no local check complained. The damage surfaced only in CI, 25
minutes into the iOS simulator job, as generated code failing to parse:

    AppVersionConfig.kt:7:97 Syntax error: Property getter or setter expected.

Inside a ``trimMargin()`` block the margin character (``|`` by default) is the
first non-whitespace character on its line, so a ``|`` that follows other
content on the same line means a newline went missing. Local variable
expansions such as ``${items.joinToString(...)}`` contain no ``|`` and are not
affected; a line that never mentions the margin is simply not checked.
"""

from __future__ import annotations

import pathlib
import re
import sys

# Skip build output and tool caches: only hand-written DSL files matter.
SKIPPED_PARTS = {".git", "build", ".gradle"}

HEREDOC = re.compile(r'"""\n(.*?)\n[ \t]*"""\s*\.trimMargin\(\)', re.S)
MARGIN_ARGUMENT = re.compile(r'\.trimMargin\(\s*"([^"]*)"\s*\)')


def check_file(path: pathlib.Path) -> list[str]:
    text = path.read_text(encoding="utf-8")
    problems: list[str] = []
    for match in HEREDOC.finditer(text):
        body = match.group(1)
        # trimMargin defaults to "|" but may be given an explicit margin.
        explicit = MARGIN_ARGUMENT.search(text[match.start(): match.start() + 4096])
        margin = explicit.group(1) if explicit else "|"
        if not margin:
            continue
        line_offset = text.count("\n", 0, match.start(1))
        for index, line in enumerate(body.splitlines(), start=line_offset + 1):
            if margin not in line:
                continue
            content_start = len(line) - len(line.lstrip())
            # Every margin character on the line must be at the same indentation
            # as the first one. A second "|" further right is the leftover from a
            # lost newline: `... = "x"                |}`.
            positions = [
                position
                for position in range(len(line))
                if line.startswith(margin, position)
            ]
            if positions == [content_start]:
                continue  # margin character leads the line, as required
            problems.append(f"{path}:{index}: {line.strip()[:90]}")
    return problems


def main() -> int:
    root = pathlib.Path(__file__).resolve().parents[2]
    problems: list[str] = []
    for path in sorted(root.rglob("*.gradle.kts")):
        if any(part in SKIPPED_PARTS for part in path.parts):
            continue
        if ".git" in path.parts:
            continue
        problems.extend(check_file(path))
    if problems:
        print(
            "Content appears before the margin character of a trimMargin block, "
            "which means a line break was lost while editing a generated source:",
            file=sys.stderr,
        )
        for problem in problems:
            print(f"  {problem}", file=sys.stderr)
        return 1
    print("trimMargin blocks are intact")
    return 0


if __name__ == "__main__":
    sys.exit(main())
