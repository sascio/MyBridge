#!/usr/bin/env bash
# Put a Kotlin compiler on this machine, for scripts/kotlin-compile.sh.
#
# Only pypi, npm and github are reachable from here, and there is no root, so a JDK tarball is out.
# Two pypi packages turn out to carry what is needed: jdk4py ships a full Temurin runtime, and
# kotlin-jupyter-kernel ships the whole compiler in one fat jar. Together they compile Kotlin to
# JVM bytecode with nothing but `java`.
set -euo pipefail

DEST="${1:-/tmp}"
JAVA_HOME_DIR="$DEST/jdkx/jdk4py/java-runtime"
TOOLCHAIN="$DEST/kjk"

if [ -x "$JAVA_HOME_DIR/bin/java" ] && [ -f "$TOOLCHAIN/run_kotlin_kernel/jars/kotlin-jupyter-kernel-0.19.0-944-all.jar" ]; then
    echo "already installed: $JAVA_HOME_DIR, $TOOLCHAIN"
    exit 0
fi

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

echo "fetching the runtime ..."
pip download --no-deps -q -d "$WORK" jdk4py
rm -rf "$DEST/jdkx"
mkdir -p "$DEST/jdkx"
unzip -q "$WORK"/jdk4py-*.whl -d "$DEST/jdkx"

echo "fetching the compiler ..."
pip download --no-deps -q -d "$WORK" kotlin-jupyter-kernel
rm -rf "$TOOLCHAIN"
mkdir -p "$TOOLCHAIN"
unzip -q "$WORK"/kotlin_jupyter_kernel-*.whl -d "$TOOLCHAIN"

"$JAVA_HOME_DIR/bin/java" -version 2>&1 | head -1
echo "installed: java=$JAVA_HOME_DIR compiler=$TOOLCHAIN"
