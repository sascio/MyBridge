#!/usr/bin/env bash
# Compile the Live TV Kotlin sources locally, without Gradle or the Android SDK.
#
# CI is a twenty-minute round trip and the only thing that was catching syntax errors, so five of
# the last rounds were spent on a missing brace or import that a compiler reports in three seconds.
# This runs the real Kotlin compiler (fetched from a pypi wheel, the only thing reachable here) over
# the files the port touches, with the JVM stdlib and the few dependencies those files need.
#
# It is not a substitute for CI: it compiles a subset, against stubs rather than Compose, and it
# cannot run tests. It exists to catch the class of mistake that has been costing whole CI cycles.
#
#   scripts/kotlin-compile.sh            # the Live TV sports package
#   scripts/kotlin-compile.sh --all      # every file under features/livetv
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TOOLCHAIN="${KOTLIN_TOOLCHAIN:-/tmp/kjk}"
JARS="$TOOLCHAIN/run_kotlin_kernel/jars"
JAVA="${KOTLIN_JAVA:-/tmp/jdkx/jdk4py/java-runtime/bin/java}"
COMPILER="$JARS/kotlin-jupyter-kernel-0.19.0-944-all.jar"

if [ ! -f "$COMPILER" ] || [ ! -x "$JAVA" ]; then
    echo "toolchain missing: run scripts/kotlin-toolchain.sh first" >&2
    exit 2
fi

TARGET="${1:---sports}"
SRC="$ROOT/composeApp/src/commonMain/kotlin/com/nuvio/app/features/livetv"

# The serialization plugin cannot be loaded here either, so the recording schedule model is
# compiled with its three serializer() calls pointed at stubs, the same way kotlin-test.sh does.
WORK="$(mktemp -d)"
sed -e 's/RecordingSchedule\.serializer()/recordingScheduleSerializer()/' \
    -e 's/SeriesRule\.serializer()/seriesRuleSerializer()/' \
    -e 's/RepeatRule\.serializer()/repeatRuleSerializer()/' \
    "$SRC/recording/LiveTvRecordingScheduleModel.kt" > "$WORK/LiveTvRecordingScheduleModel.kt"

STUBS="$ROOT/scripts/compile-stubs"
# The filter package is model-side and small; it goes in so LiveTvModels resolves.
FILTER="$SRC/filter"

case "$TARGET" in
    --all)    FILES=$(find "$SRC" "$STUBS" -name '*.kt' | grep -v '/iosMain/') ;;
    --sports) FILES=$(find "$SRC/sports" "$STUBS" -name '*.kt' \
                          ! -name 'kotlin-test.kt' ! -name 'test-runner.kt' \
                          ! -name 'LiveTvSportsFiles.kt' ! -name 'LiveTvSportsLocalTime.kt' ! -name 'LiveTvSportsScreen.kt' ! -name 'LiveTvSportsReminderHost.kt' \
                          ! -name 'LiveTvRecordingScheduleModel.kt'
                      find "$FILTER" -name '*.kt' 2>/dev/null
                      echo "$SRC/LiveTvModels.kt"
                      echo "$SRC/LiveTvTitleMarks.kt"
                      echo "$WORK/LiveTvRecordingScheduleModel.kt") ;;
    *)        FILES=$(find "$SRC/sports" "$STUBS" -name '*.kt' \
                          ! -name 'kotlin-test.kt' ! -name 'test-runner.kt' \
                          ! -name 'LiveTvSportsFiles.kt' ! -name 'LiveTvSportsLocalTime.kt' ! -name 'LiveTvSportsScreen.kt' ! -name 'LiveTvSportsReminderHost.kt' \
                          ! -name 'LiveTvRecordingScheduleModel.kt'
                      find "$FILTER" -name '*.kt' 2>/dev/null
                      echo "$SRC/LiveTvModels.kt"
                      echo "$SRC/LiveTvTitleMarks.kt"
                      echo "$WORK/LiveTvRecordingScheduleModel.kt") ;;
esac

OUT="$(mktemp -d)"
trap 'rm -rf "$OUT" "$WORK"' EXIT

# The stdlib plus the serialization jar the models use. Compose is stubbed only where the port
# needs it, which is nowhere: these files are model, parser and pure-function code.
CP="$JARS/kotlin-stdlib-2.3.10-RC.jar:$JARS/kotlinx-serialization-json-jvm-1.9.0.jar:$JARS/kotlinx-serialization-core-jvm-1.9.0.jar"

echo "compiling $(echo "$FILES" | wc -l | tr -d ' ') files ..."
# shellcheck disable=SC2086
"$JAVA" -cp "$COMPILER" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib -classpath "$CP" -nowarn -Xmulti-platform -d "$OUT" $FILES 2>&1 \
    | grep -vE "^WARNING|^warning:|^$" \
    | sed "s|$ROOT/||" > "$OUT/log"
# The serialization compiler plugin is not loaded here, so `serializer()` never resolves and the
# type parameters around it are reported. Those lines are dropped; every other diagnostic stands.
grep -vE "'serializer'|cannot infer type for type parameter '[RT]'" "$OUT/log" >&2 || true
real=$(grep -cE "error:" "$OUT/log" || true)
ignored=$(grep -cE "error:.*('serializer'|cannot infer type for type parameter '[RT]')" "$OUT/log" || true)
case "$real" in
    "$ignored") echo "OK (no errors beyond the serialization plugin's)" ;;
    *) echo "FAILED: $((real - ignored)) error(s)" ;;
esac
[ "$real" = "$ignored" ]
