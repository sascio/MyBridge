#!/usr/bin/env python3
"""Print APK on-disk size and uncompressed ZIP contents. Not a substitute for aapt.

Every packaged native library is reported individually, not only as a per-ABI
total, because that is the level at which native-packaging regressions appear.
The GitHub job log needs log scope to read, so the same data is also published
as check-run annotations and as a job summary, which stay readable without it.

A previous release can be supplied with --baseline so each ABI and each native
library is compared against it.
"""

from __future__ import annotations

import argparse
import collections
import json
import os
import sys
import zipfile
from pathlib import Path

# GitHub keeps only the first ten annotations of a step, so the whole step has
# to share one budget. Spend it on per-ABI coverage (one APK size row and one
# native-payload row for every ABI) before spending anything on per-library
# rows, otherwise the first APK alphabetically consumes the entire allowance
# and the other ABIs are silent. The uncapped detail always goes to the job
# summary and the log.
ANNOTATION_BUDGET = 10

# How many per-library rows to promote to an annotation, after per-ABI coverage.
ANNOTATED_LIBRARIES = 4

# A native library this much larger than its baseline is called out explicitly.
REGRESSION_THRESHOLD = 1 * 1024 * 1024

# Libraries that must never reach the APK again. They duplicate code that the
# JNI library already links statically, so shipping them only costs download
# size. Checking this from the packaged ZIP, rather than trusting the Gradle
# exclusion, means a re-added dependency cannot slip through unnoticed.
UNWANTED_LIBRARIES = ("libsherpa-onnx-c-api.so", "libsherpa-onnx-cxx-api.so")

# The JNI library the Kotlin bindings actually load. If this is missing Audio
# Sync cannot work at all, so its absence is a hard failure, not a note.
REQUIRED_LIBRARIES = ("libsherpa-onnx-jni.so",)


def mb(n: int) -> str:
    return f"{n / (1024 * 1024):.2f} MiB"


def human_delta(n: int) -> str:
    if n == 0:
        return "no change"
    return f"{'+' if n > 0 else '-'}{abs(n) / (1024 * 1024):.2f} MiB"


def notice(title: str, message: str) -> None:
    """Emit one GitHub annotation.

    The job log is only visible with log scope; an annotation is part of the
    published check run, which keeps release evidence auditable.
    """
    # An annotation carries a single line, so collapse any newlines.
    print(f"::notice title={title}::{message.replace(chr(10), ' ').strip()}")


class Apk:
    """Measured contents of one APK."""

    def __init__(self, path: Path) -> None:
        self.path = path
        self.on_disk = path.stat().st_size
        self.buckets: collections.Counter[str] = collections.Counter()
        self.so_rows: list[tuple[int, str, str, str]] = []  # (size, abi, name, entry)
        self.abis: set[str] = set()
        self.entries: list[tuple[int, int, str]] = []
        self._read()

    def _read(self) -> None:
        with zipfile.ZipFile(self.path) as z:
            for info in z.infolist():
                name = info.filename
                usize = info.file_size
                self.entries.append((usize, info.compress_size, name))
                parts = name.split("/")
                if parts[0] == "lib" and len(parts) >= 3:
                    abi = parts[1]
                    self.abis.add(abi)
                    self.buckets[f"lib/{abi}"] += usize
                    if name.endswith(".so"):
                        self.so_rows.append((usize, abi, parts[-1], name))
                elif name.startswith("classes") and name.endswith(".dex"):
                    self.buckets["dex"] += usize
                elif name.startswith("assets/"):
                    self.buckets["assets"] += usize
                elif name.startswith("res/"):
                    self.buckets["res"] += usize
                elif name == "resources.arsc":
                    self.buckets["resources.arsc"] += usize
                elif name.startswith("META-INF/"):
                    self.buckets["META-INF"] += usize
                else:
                    self.buckets["other"] += usize
        self.uncompressed = sum(usize for usize, _csize, _name in self.entries)

    def abi_total(self, abi: str) -> int:
        return self.buckets[f"lib/{abi}"]

    def largest(self, count: int = ANNOTATED_LIBRARIES) -> list[tuple[int, str, str, str]]:
        return sorted(self.so_rows, reverse=True)[:count]

    def packaged(self, filename: str) -> dict[str, int]:
        """Map ABI -> uncompressed size for every copy of one library."""
        return {abi: usize for usize, abi, name, _entry in self.so_rows if name == filename}

    def verify_native_set(self) -> list[str]:
        """Return one line per ABI stating the unwanted/required audit result."""
        lines: list[str] = []
        for abi in sorted(self.abis):
            present = [lib for lib in UNWANTED_LIBRARIES if abi in self.packaged(lib)]
            missing = [lib for lib in REQUIRED_LIBRARIES if abi not in self.packaged(lib)]
            if present:
                lines.append(f"FAIL {abi}: unwanted native library packaged: {', '.join(present)}")
            elif missing:
                lines.append(f"FAIL {abi}: required native library missing: {', '.join(missing)}")
            else:
                lines.append(f"OK {abi}: no unwanted sherpa C API libraries, JNI library present")
        return lines


def parse_baseline(spec: str) -> list[dict]:
    """Read an inventory written by --emit-json.

    The file holds one record per APK, so a multi-ABI run can record all of its
    artifacts once and compare against them later.
    """
    try:
        data = json.loads(Path(spec).read_text())
    except (OSError, ValueError) as exc:
        raise SystemExit(f"cannot read --baseline {spec}: {exc}") from exc
    if isinstance(data, dict):
        data = [data]
    if not isinstance(data, list) or not all(isinstance(d, dict) for d in data):
        raise SystemExit(f"--baseline {spec} is not an apk-size-report inventory")
    return data


def summarize(apk: Apk, baseline: dict | None) -> list[str]:
    """Build the markdown job summary. Returns lines."""
    lines: list[str] = []
    lines.append(f"### `{apk.path.name}`")
    lines.append("")
    lines.append(f"- on-disk (zip): **{mb(apk.on_disk)}**")
    lines.append(f"- uncompressed sum: {apk.uncompressed:,} B ({mb(apk.uncompressed)})")
    lines.append(f"- ABIs packaged: {', '.join(sorted(apk.abis)) or '(none)'}")
    if baseline:
        prev = baseline.get("on_disk", 0)
        lines.append(
            f"- on-disk vs `{baseline.get('name', 'baseline')}`: "
            f"{mb(prev)} → {mb(apk.on_disk)} ({human_delta(apk.on_disk - prev)})"
        )
    lines.append("")
    if apk.abis:
        lines.append("#### Native set audit")
        lines.append("")
        for line in apk.verify_native_set():
            lines.append(f"- `{line}`")
        lines.append("")
    lines.append("#### Native payload per ABI")
    lines.append("")
    lines.append("| ABI | native total | baseline | delta |")
    lines.append("|---|---|---|---|")
    for abi in sorted(apk.abis):
        total = apk.abi_total(abi)
        cell_base, cell_delta = "—", "—"
        if baseline:
            base_abi = baseline.get("abis", {}).get(abi)
            if base_abi is not None:
                cell_base = mb(base_abi)
                cell_delta = human_delta(total - base_abi)
        lines.append(f"| `{abi}` | {mb(total)} | {cell_base} | {cell_delta} |")
    lines.append("")
    lines.append("#### Packaged native libraries")
    lines.append("")
    lines.append("| ABI | library | size | baseline | delta |")
    lines.append("|---|---|---|---|---|")
    base_libs = (baseline or {}).get("libraries", {})
    for usize, abi, name, _entry in sorted(apk.so_rows, reverse=True):
        key = f"{abi}/{name}"
        base = base_libs.get(key)
        cell_base = mb(base) if base is not None else "—"
        cell_delta = human_delta(usize - base) if base is not None else "—"
        lines.append(f"| `{abi}` | `{name}` | {mb(usize)} | {cell_base} | {cell_delta} |")
    if not apk.so_rows:
        lines.append("| — | *(no native libraries packaged)* | — | — | — |")
    lines.append("")
    return lines


def report(apk: Apk, *, baseline: dict | None, annotate: bool) -> None:
    print(f"APK {apk.path.name}")
    print(f"  on-disk (zip)     {apk.on_disk:>12}  {mb(apk.on_disk)}")
    print(f"  uncompressed sum  {apk.uncompressed:>12}  {mb(apk.uncompressed)}")
    print(f"  ABIs packaged     {', '.join(sorted(apk.abis)) or '(none)'}")
    print("  buckets (uncompressed):")
    for key, total in sorted(apk.buckets.items(), key=lambda kv: kv[1], reverse=True):
        print(f"    {key:<22} {total:>12}  {mb(total)}")
    print("  native total per ABI:")
    for abi in sorted(apk.abis):
        print(f"    {abi:<22} {apk.abi_total(abi):>12}  {mb(apk.abi_total(abi))}")
    print("  native .so (largest first):")
    for usize, abi, name, _entry in sorted(apk.so_rows, reverse=True):
        print(f"    {usize:>12}  {mb(usize):>10}  {abi:<12} {name}")
    print("  top 20 entries (uncompressed):")
    for usize, csize, name in sorted(apk.entries, reverse=True)[:20]:
        print(f"    {usize:>12}  c={csize:>10}  {name}")
    if apk.abis:
        print("  native set audit:")
        for line in apk.verify_native_set():
            print(f"    {line}")
    print()

    if not annotate:
        return


def annotate_all(measured: list[Apk], baselines: list[dict | None]) -> None:
    """Emit annotations across every APK within one shared budget.

    Ordering is deliberate: size and native-payload rows for all APKs come
    first, so every ABI is represented even when the budget runs out. Growth
    warnings then take precedence over plain per-library rows, because a
    library that grew is the thing a reviewer must not miss.
    """
    planned: list[tuple[str, str]] = []

    for apk, baseline in zip(measured, baselines):
        top = ", ".join(
            f"{key} {apk.buckets[key] / (1024 * 1024):.1f} MiB"
            for key in sorted(apk.buckets, key=lambda k: apk.buckets[k], reverse=True)[:4]
        )
        planned.append((
            "APK size",
            f"{apk.path.name} {mb(apk.on_disk)} on disk; "
            f"ABIs {', '.join(sorted(apk.abis)) or '(none)'}; uncompressed {top}",
        ))
        for abi in sorted(apk.abis):
            planned.append(("Native payload", f"{apk.path.name} lib/{abi} {mb(apk.abi_total(abi))}"))

    # Growth against a supplied baseline outranks plain inventory rows.
    for apk, baseline in zip(measured, baselines):
        if not baseline:
            continue
        base_libs = baseline.get("libraries", {})
        for usize, abi, name, _entry in sorted(apk.so_rows, reverse=True):
            base = base_libs.get(f"{abi}/{name}")
            if base is not None and usize - base >= REGRESSION_THRESHOLD:
                planned.append((
                    "Native library grew",
                    f"{apk.path.name} {abi}/{name} {mb(base)} → {mb(usize)} "
                    f"({human_delta(usize - base)}) since {baseline.get('name', 'baseline')}",
                ))
        prev = baseline.get("on_disk")
        if prev:
            planned.append((
                "APK size vs baseline",
                f"{apk.path.name} {mb(prev)} → {mb(apk.on_disk)} "
                f"({human_delta(apk.on_disk - prev)}) vs {baseline.get('name', 'baseline')}",
            ))

    for apk in measured:
        for usize, abi, name, _entry in apk.largest(ANNOTATED_LIBRARIES):
            planned.append(("Native library", f"{apk.path.name} {abi}/{name} {mb(usize)}"))

    kept = planned[:ANNOTATION_BUDGET]
    for title, message in kept:
        notice(title, message)

    dropped = len(planned) - len(kept)
    if dropped:
        print(
            f"note: {dropped} further annotation(s) omitted; GitHub keeps "
            f"{ANNOTATION_BUDGET} per step. Full detail is in the job summary."
        )


def write_summary(paths: list[Apk], baselines: list[dict | None]) -> None:
    """Publish to the job summary when running inside Actions."""
    target = os.environ.get("GITHUB_STEP_SUMMARY")
    if not target:
        return
    lines: list[str] = ["## APK size report", ""]
    for apk, baseline in zip(paths, baselines):
        lines.extend(summarize(apk, baseline))
        lines.append("")
    with open(target, "a", encoding="utf-8") as handle:
        handle.write("\n".join(lines) + "\n")


def to_json(apk: Apk) -> dict:
    return {
        "name": apk.path.name,
        "on_disk": apk.on_disk,
        "uncompressed": apk.uncompressed,
        "abis": {abi: apk.abi_total(abi) for abi in sorted(apk.abis)},
        "libraries": {f"{abi}/{name}": usize for usize, abi, name, _ in apk.so_rows},
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apks", nargs="+", help="APK files, or directories containing them")
    parser.add_argument("--notice", action="store_true",
                        help="also emit check-run annotations (GitHub Actions)")
    parser.add_argument("--baseline", action="append", default=[],
                        help="baseline JSON written by --emit-json (repeatable, matched by file stem)")
    parser.add_argument("--emit-json", metavar="PATH",
                        help="write the measured inventory so a later run can compare against it")
    args = parser.parse_args()

    apks: list[Path] = []
    for raw in args.apks:
        path = Path(raw)
        if path.is_dir():
            apks.extend(sorted(path.glob("*.apk")))
        else:
            apks.append(path)
    if not apks:
        print("no APKs found", file=sys.stderr)
        return 1

    baselines_by_stem: dict[str, dict] = {}
    for spec in args.baseline:
        for data in parse_baseline(spec):
            stem = Path(str(data.get("name", ""))).stem
            if stem:
                baselines_by_stem[stem] = data

    measured = [Apk(apk) for apk in apks]
    paired = [baselines_by_stem.get(apk.path.stem) for apk in measured]
    for apk, baseline in zip(measured, paired):
        report(apk, baseline=baseline, annotate=args.notice)

    if args.notice:
        annotate_all(measured, paired)

    write_summary(measured, paired)

    if args.emit_json:
        inventory = [to_json(apk) for apk in measured]
        Path(args.emit_json).write_text(json.dumps(inventory, indent=2) + "\n", encoding="utf-8")
        print(f"wrote {args.emit_json}")

    # A packaged APK that still carries the unwanted libraries, or has lost the
    # JNI library, fails the build: this is the regression this report exists to
    # catch, and a note in a table is too easy to miss.
    failures = [
        line for apk in measured for line in apk.verify_native_set() if line.startswith("FAIL")
    ]
    if failures:
        for line in failures:
            print(f"::error title=Native packaging::{line}")
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
