#!/usr/bin/env python3
"""Catch the cheap Kotlin mistakes before a full Gradle build does.

A CI build takes roughly fifteen minutes and reports one batch of errors at a
time. Three kinds of error account for most of those round trips and are cheap to
detect from the source alone:

  * a `Res.string.foo` reference with no `<string name="foo">` in `strings.xml`
  * an import of a Compose scope extension (`Modifier.weight`,
    `Modifier.matchParentSize`) as if it were a top-level function
  * a defaulted parameter or constructor property with no trailing comma, which
    only shows up once the next parameter follows it
  * an import of one of our own symbols from the wrong package, which reads as a
    missing import until the compiler says "unresolved reference"

Only files changed against a base ref are checked, so the scan stays fast and
does not drown in pre-existing patterns. The command in `MainAppContent.kt`
that routes user-facing text through the localization helper is skipped for the
resource check, because its strings are not literal `Res.string` references.

Usage:
    python3 scripts/kotlin-source-preflight.py [--base origin/main]
"""

from __future__ import annotations

import argparse
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
KT_SUFFIX = ".kt"

# Imports that look plausible but are not top-level functions.
BAD_IMPORTS = {
    "androidx.compose.foundation.layout.weight",
    "androidx.compose.foundation.layout.matchParentSize",
}

DECLARATION = re.compile(r"\b(fun|class|constructor\()")
BACKTICKED_FUNCTION = re.compile(r"\bfun\s+`([^`]+)`\s*\(")
# Kotlin/Native's symbol mangling rejects these inside a backticked declaration.
NATIVE_ILLEGAL_NAME_CHARS = {",", "(", ")"}
DEFAULTED_PROPERTY = re.compile(r"^    (val|var) \w+: .*=(?!=).*[^,\s]$")

# JDK-only members that compile for the Android target and fail Kotlin/Native. Each one
# below has already broken the iOS build at least once, or is the same family: a Map
# method the common stdlib does not declare, and the JVM synchronisation annotation.
# ``putIfAbsent`` cost a full iOS cycle - Android stayed green while iphonesimulator
# failed on "Unresolved reference".
JVM_ONLY_MEMBERS = {
    ".putIfAbsent(": "putIfAbsent is a JVM-only Map method; use `if (key !in map) map[key] = value`",
    ".computeIfAbsent(": "computeIfAbsent is a JVM-only Map method; use getOrPut",
    ".computeIfPresent(": "computeIfPresent is a JVM-only Map method",
    "@Synchronized": "@Synchronized does not exist on Kotlin/Native",
}


def changed_kotlin_files(base: str) -> list[str]:
    result = subprocess.run(
        ["git", "diff", "--name-only", f"{base}...HEAD"],
        cwd=ROOT,
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0:
        raise SystemExit(f"git diff failed: {result.stderr.strip()}")
    return [line for line in result.stdout.split() if line.endswith(KT_SUFFIX)]


def defined_strings() -> set[str]:
    values = ROOT / "composeApp/src/commonMain/composeResources/values"
    return {name for path in values.glob("*.xml")
            for name in re.findall(r'<string name="([^"]+)"', path.read_text())}


def symbol_index() -> dict[str, set[str]]:
    """Top-level declarations of our own code, by name -> declaring package."""
    index: dict[str, set[str]] = {}
    declared = re.compile(
        r"^(?:internal |private |public )?(?:expect )?"
        r"(?:fun|class|object|val|data class|sealed interface|interface|enum class) (\w+)",
        re.M,
    )
    for path in (ROOT / "composeApp/src").rglob(KT_SUFFIX):
        text = path.read_text()
        package = re.search(r"^package ([\w.]+)", text, re.M)
        if package is None:
            continue
        for name in declared.findall(text):
            index.setdefault(name, set()).add(package.group(1))
    return index


def check_wrong_package(relative: str, text: str, index: dict[str, set[str]]) -> list[str]:
    package = re.search(r"^package ([\w.]+)", text, re.M)
    if package is None:
        return []
    here = package.group(1)
    problems: list[str] = []
    for imported_package, name in re.findall(r"^import ([a-z][\w.]*)\.([A-Za-z]\w*)$", text, re.M):
        if not imported_package.startswith("com.nuvio"):
            continue
        declaring = index.get(name)
        # Only flag names we can place; anything else may be a genuine external symbol.
        if declaring is None or imported_package in declaring or here in declaring:
            continue
        problems.append(
            f"{relative}: {name} is declared in {sorted(declaring)}, not {imported_package}"
        )
    return problems


def is_char_literal(text: str, index: int) -> bool:
    """Whether the `'` at [index] opens a character literal rather than appearing in prose."""
    if index + 2 < len(text) and text[index + 1] == "\\":
        return index + 3 < len(text) and text[index + 3] == "'"
    return index + 2 < len(text) and text[index + 2] == "'" and text[index + 1] != "\n"


def check_braces(relative: str, text: str) -> list[str]:
    """The file's braces must balance and never go negative.

    A cut-and-paste edit can take a declaration's closing brace with it, which leaves the rest of
    the file nested inside the one above: it still looks like valid Kotlin to the eye, but every
    symbol after it becomes unreachable and the compiler reports them as unresolved references
    somewhere else entirely. Braces inside strings and comments are skipped so that a feed URL or
    a comment can't throw the count.
    """
    depth = 0
    index = 0
    length = len(text)
    line = 1
    while index < length:
        char = text[index]
        if char == "\n":
            line += 1
            index += 1
        elif text.startswith("//", index):
            end = text.find("\n", index)
            index = length if end < 0 else end
        elif text.startswith("/*", index):
            end = text.find("*/", index + 2)
            if end < 0:
                break
            line += text.count("\n", index, end)
            index = end + 2
        elif text.startswith('"""', index):
            end = text.find('"""', index + 3)
            if end < 0:
                break
            line += text.count("\n", index, end)
            # A raw string ending in a quote ("""{"a":1}""") closes with four, and consuming only
            # three would leave one behind to start a string that never ends.
            while end < length and text[end] == '"':
                end += 1
            index = end
        elif char == '"':
            index += 1
            while index < length and text[index] != '"':
                if text[index] == "\\":
                    index += 1
                index += 1
            index += 1
        elif char == "`":
            # A backtick name may contain apostrophes ("a session the feed leaves on for hours").
            end = text.find("`", index + 1)
            index = length if end < 0 else end + 1
        elif char == "'" and is_char_literal(text, index):
            index += 1
            while index < length and text[index] != "'":
                if text[index] == "\\":
                    index += 1
                index += 1
            index += 1
        elif char == "{":
            depth += 1
            index += 1
        elif char == "}":
            depth -= 1
            if depth < 0:
                return [f"{relative}:{line}: closes a brace that was never opened"]
            index += 1
        else:
            index += 1
    if depth != 0:
        return [f"{relative}: {depth} unclosed brace(s) - the file's last declaration never ends"]
    return []


def check_unterminated_strings(relative: str, text: str) -> list[str]:
    """A single-line string that runs past its line's end.

    Writing a multi-line playlist literal with single quotes instead of a raw string
    compiles for nobody, but the compiler only says so after a full Gradle cycle. The
    brace scanner skips strings, so it steps over this silently; catching it here costs
    a millisecond and saves that cycle.
    """
    problems: list[str] = []
    index = 0
    length = len(text)
    line = 1
    while index < length:
        char = text[index]
        if char == "\n":
            line += 1
            index += 1
        elif text.startswith("//", index):
            end = text.find("\n", index)
            index = length if end < 0 else end
        elif text.startswith("/*", index):
            end = text.find("*/", index + 2)
            if end < 0:
                break
            line += text.count("\n", index, end)
            index = end + 2
        elif text.startswith('"""', index):
            end = text.find('"""', index + 3)
            if end < 0:
                break
            line += text.count("\n", index, end)
            while end < length and text[end] == '"':
                end += 1
            index = end
        elif char == '"':
            start_line = line
            index += 1
            terminated = False
            while index < length and text[index] != "\n":
                if text[index] == "\\":
                    index += 2
                    continue
                if text[index] == '"':
                    terminated = True
                    index += 1
                    break
                index += 1
            if not terminated:
                problems.append(
                    f"{relative}:{start_line}: a string is opened and never closed on its line - "
                    "a multi-line literal needs triple quotes"
                )
                # Skip the rest of the line so the same mistake is reported once.
                end = text.find("\n", index)
                index = length if end < 0 else end
        elif char == "`":
            end = text.find("`", index + 1)
            index = length if end < 0 else end + 1
        elif char == "'" and is_char_literal(text, index):
            index += 1
            while index < length and text[index] != "'":
                if text[index] == "\\":
                    index += 1
                index += 1
            index += 1
        else:
            index += 1
    return problems


_SEALED_SINGLETONS: dict[object, set[str]] = {}


def data_objects_of_sealed_interfaces() -> set[str]:
    """`Outer.Name` for every data object declared inside a sealed interface.

    `mutableStateOf(Outer.Name)` infers `Outer.Name`'s own type, not the interface, so a
    later assignment of another case is "type mismatch: actual type is ..., but
    Outer.Name was expected". It compiles for nobody and only shows up in a full build.
    """
    # The scan reads the whole source tree, so it is done once per ROOT rather than once
    # per changed file.
    if ROOT in _SEALED_SINGLETONS:
        return _SEALED_SINGLETONS[ROOT]
    names: set[str] = set()
    _SEALED_SINGLETONS[ROOT] = names
    root = ROOT / "composeApp/src"
    if not root.is_dir():
        return names
    for path in root.rglob("*.kt"):
        try:
            text = path.read_text(encoding="utf-8", errors="ignore")
        except OSError:
            continue
        for match in re.finditer(r"\b(?:sealed\s+)(?:interface|class)\s+(\w+)[^{]*\{", text):
            container = match.group(1)
            depth = 0
            index = match.end() - 1
            while index < len(text):
                if text[index] == "{":
                    depth += 1
                elif text[index] == "}":
                    depth -= 1
                    if depth == 0:
                        break
                index += 1
            body = text[match.end():index]
            for inner in re.finditer(r"\bdata\s+object\s+(\w+)", body):
                names.add(f"{container}.{inner.group(1)}")
    return names


def check_state_of_singleton(relative: str, text: str, singletons: set[str]) -> list[str]:
    """A `mutableStateOf` seeded with a sealed interface's data object."""
    if not singletons:
        return []
    problems: list[str] = []
    for number, line in enumerate(text.split("\n"), 1):
        if "mutableStateOf(" not in line:
            continue
        for match in re.finditer(r"mutableStateOf\s*\(\s*([A-Za-z_][\w.]*)\s*\)", line):
            if match.group(1) in singletons:
                problems.append(
                    f"{relative}:{number}: mutableStateOf({match.group(1)}) infers the object's own "
                    f"type - write mutableStateOf<TheInterface>({match.group(1)})"
                )
    return problems


def check_file(
    relative: str,
    strings: set[str],
    index: dict[str, set[str]] | None = None,
) -> list[str]:
    path = ROOT / relative
    if not path.exists():
        return []
    text = path.read_text()
    problems: list[str] = check_braces(relative, text)
    problems.extend(check_unterminated_strings(relative, text))
    problems.extend(check_state_of_singleton(relative, text, data_objects_of_sealed_interfaces()))

    # Resource references: only the files that use Res.string directly.
    uses_resource_api = "Res.string." in text
    if uses_resource_api and not relative.endswith("MainAppContent.kt"):
        used = set(re.findall(r"Res\.string\.([A-Za-z0-9_]+)", text))
        problems.extend(
            f"{relative}: Res.string.{name} has no <string> entry" for name in sorted(used - strings)
        )
        # A generated resource is an extension property, so `Res.string.foo` needs
        # either `import ...resources.foo` or the wildcard import. Android builds the
        # common code and the missing import reads as "Unresolved reference 'foo'".
        if "import nuvio.composeapp.generated.resources.*" not in text:
            imports = set(re.findall(r"^import nuvio\.composeapp\.generated\.resources\.([A-Za-z0-9_]+)$", text, re.M))
            problems.extend(
                f"{relative}: Res.string.{name} is used but not imported"
                for name in sorted(used - imports - {"Res"})
            )

    for imported in re.findall(r"^import ([\w.]+)$", text, re.M):
        if imported in BAD_IMPORTS:
            problems.append(f"{relative}: {imported} is a scope extension, not an import")

    if index is not None:
        problems.extend(check_wrong_package(relative, text, index))

    if relative.endswith(".kt") and "/commonMain/" in f"/{relative}":
        for member, message in JVM_ONLY_MEMBERS.items():
            for number, line in enumerate(text.split("\n"), 1):
                stripped = line.strip()
                if stripped.startswith(("//", "*", "/*")):
                    continue
                if member in line:
                    problems.append(f"{relative}:{number}: {message}")

    # Kotlin/Native turns a backticked name into a symbol, so characters that are
    # legal identifiers on the JVM (a comma, parentheses) fail the iOS compile.
    # Common test sources are compiled for both targets, so catch them here.
    if relative.endswith(".kt") and "/common" in f"/{relative}" and "/commonMain/" not in f"/{relative}":
        for number, line in enumerate(text.split("\n"), 1):
            match = BACKTICKED_FUNCTION.search(line)
            if match is None:
                continue
            illegal = sorted(set(match.group(1)) & NATIVE_ILLEGAL_NAME_CHARS)
            if illegal:
                rendered = ", ".join(repr(char) for char in illegal)
                problems.append(
                    f"{relative}:{number}: backticked name contains {rendered}; "
                    "Kotlin/Native rejects it in a symbol name"
                )

    lines = text.split("\n")
    for index, line in enumerate(lines):
        if not DEFAULTED_PROPERTY.match(line):
            continue
        following = lines[index + 1].strip() if index + 1 < len(lines) else ""
        if not following or following.startswith((")", "//", "/*", "}")):
            continue
        # Confirm the line really sits in a declaration's parameter list rather
        # than a call's argument list, where a trailing comma is optional.
        cursor = index - 1
        in_declaration = False
        while cursor >= 0 and index - cursor < 40:
            previous = lines[cursor].rstrip()
            if previous.endswith((")", "{")):
                break
            if DECLARATION.search(previous):
                in_declaration = True
                break
            cursor -= 1
        if in_declaration:
            problems.append(f"{relative}:{index + 1}: missing comma after defaulted parameter")
    return problems


def check_route_registration() -> list[str]:
    """Every declared AppRoute needs a NavDisplay entry and a saved-state subclass.

    Both omissions compile. The entry one crashes the moment something navigates
    to the route; the subclass one only crashes on process death, which is the
    hardest kind to reproduce, so it is checked here rather than discovered.
    """
    routes_path = ROOT / "composeApp/src/commonMain/kotlin/com/nuvio/app/navigation/Routes.kt"
    app_path = ROOT / "composeApp/src/commonMain/kotlin/com/nuvio/app/MainAppContent.kt"
    nav_path = ROOT / "composeApp/src/commonMain/kotlin/com/nuvio/app/AppNavigationSupport.kt"
    for path in (routes_path, app_path, nav_path):
        if not path.exists():
            return []
    declared = set(
        re.findall(
            r"^(?:data\s+)?(?:class|object)\s+([A-Za-z0-9_]+Route)\b",
            routes_path.read_text(),
            re.M,
        )
    )
    entries = set(re.findall(r"entry<([A-Za-z0-9_]+Route)>", app_path.read_text()))
    subclasses = set(
        re.findall(r"subclass\(([A-Za-z0-9_]+Route)::class", nav_path.read_text())
    )
    problems = [
        f"navigation/Routes.kt: {name} is declared but has no entry<...> in MainAppContent.kt"
        for name in sorted(declared - entries)
    ]
    problems += [
        f"navigation/Routes.kt: {name} is declared but not registered in "
        "AppNavigationSupport.kt, so restoring it after process death crashes"
        for name in sorted(declared - subclasses)
    ]
    problems += [
        f"MainAppContent.kt: entry<{name}> references a route that is not declared in Routes.kt"
        for name in sorted(entries - declared)
    ]
    return problems


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", default="origin/main", help="ref to diff against")
    args = parser.parse_args()

    files = changed_kotlin_files(args.base)
    strings = defined_strings()
    index = symbol_index()
    problems: list[str] = []
    for relative in files:
        problems.extend(check_file(relative, strings, index))
    problems.extend(check_route_registration())

    if problems:
        print("\n".join(problems))
        print(f"\n{len(problems)} problem(s) in {len(files)} changed Kotlin file(s)")
        return 1
    print(f"Kotlin source preflight clean across {len(files)} changed file(s)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
