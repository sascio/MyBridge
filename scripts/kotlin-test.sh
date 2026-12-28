#!/usr/bin/env bash
# Run the Live TV sports tests locally.
#
# Compiles commonMain and commonTest with the local toolchain, then runs every @Test with a small
# reflective runner, because the real kotlin-test and JUnit jars are on Maven Central and not
# reachable here. Output is the same shape as the CI reporter reads: "<n> tests completed, <m>
# failed", then one "FAILED Class > test" block per failure with its line.
#
#   scripts/kotlin-test.sh                # every sports test
#   scripts/kotlin-test.sh Feeds          # only classes whose name contains "Feeds"
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TOOLCHAIN="${KOTLIN_TOOLCHAIN:-/tmp/kjk}"
JARS="$TOOLCHAIN/run_kotlin_kernel/jars"
JAVA="${KOTLIN_JAVA:-/tmp/jdkx/jdk4py/java-runtime/bin/java}"
COMPILER="$JARS/kotlin-jupyter-kernel-0.19.0-944-all.jar"
FILTER="${1:-}"

if [ ! -f "$COMPILER" ] || [ ! -x "$JAVA" ]; then
    echo "toolchain missing: run scripts/kotlin-toolchain.sh first" >&2
    exit 2
fi

MAIN="$ROOT/composeApp/src/commonMain/kotlin/com/nuvio/app/features/livetv"
# Both suites: the sports ports and the filter/display rules. The filter tests were
# written but never compiled by this script, so a change that broke them passed here
# and only failed in CI.
TEST_DIRS=(
    "$ROOT/composeApp/src/commonTest/kotlin/com/nuvio/app/features/livetv/sports"
    "$ROOT/composeApp/src/commonTest/kotlin/com/nuvio/app/features/livetv/filter"
    "$ROOT/composeApp/src/commonTest/kotlin/com/nuvio/app/features/livetv/multiview"
    "$ROOT/composeApp/src/commonTest/kotlin/com/nuvio/app/features/livetv/m3u"
)
STUBS="$ROOT/scripts/compile-stubs"
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT

CP="$JARS/kotlin-stdlib-2.3.10-RC.jar:$JARS/kotlinx-serialization-json-jvm-1.9.0.jar:$JARS/kotlinx-serialization-core-jvm-1.9.0.jar"

# The serialization compiler plugin cannot be loaded here, so the four generated serializer()
# calls have nothing to resolve to. A copy of that one file is compiled with them pointed at a stub
# that throws, so a JSON round-trip test fails visibly instead of passing against a fake.
WORK="$OUT/src"
mkdir -p "$WORK"
sed -e 's/sportsJson\.encodeToString(serializer(), this)/sportsJson.encodeToString(SettingsSerializer(), this)/' \
    -e 's/sportsJson\.decodeFromString(serializer(), raw)/sportsJson.decodeFromString(SettingsSerializer(), raw)/' \
    "$MAIN/sports/LiveTvSportsSettings.kt" > "$WORK/LiveTvSportsSettings.kt"
# Two classes in this file, each with its own generated serializer; the first pair above is the
# settings object, the second the follows. Give the second pair its own name.
python3 - "$WORK/LiveTvSportsSettings.kt" <<'PYEOF'
import sys
path = sys.argv[1]
text = open(path).read()
# The follows class is declared after the settings class; its two calls are the last two.
first = text.find("SettingsSerializer()")
second = text.find("SettingsSerializer()", text.find("class LiveTvSportsFollows"))
if second > 0:
    head, tail = text[:second], text[second:]
    tail = tail.replace("SettingsSerializer()", "FollowsSerializer()")
    text = head + tail
open(path, "w").write(text)
PYEOF

# Same trick for the one serializer() call in the recording schedule model: the generated
# serializer does not exist, so it is replaced with the stub.
sed -e 's/RecordingSchedule\.serializer()/recordingScheduleSerializer()/' \
    -e 's/SeriesRule\.serializer()/seriesRuleSerializer()/' \
    -e 's/RepeatRule\.serializer()/repeatRuleSerializer()/' \
    "$MAIN/recording/LiveTvRecordingScheduleModel.kt" > "$WORK/LiveTvRecordingScheduleModel.kt"

# The two expect declarations cannot coexist with actuals in one module, so their JVM actuals in
# scripts/compile-stubs/livetv-jvm.kt stand in for them and the expect files are left out. The
# behaviour is the same as the Android actuals, so the day and cache tests test the real logic.

mapfile -t FILES < <(
    find "$STUBS" -name '*.kt' ! -name 'kotlin-test.kt' ! -name 'test-runner.kt'
    find "$MAIN/sports" -name '*.kt' ! -name 'LiveTvSportsSettings.kt' ! -name 'LiveTvSportsFiles.kt' ! -name 'LiveTvSportsLocalTime.kt' ! -name 'LiveTvSportsScreen.kt' ! -name 'LiveTvSportsReminderHost.kt' ! -name 'LiveTvSportsChannelPicker.kt' ! -name 'LiveTvSportsHighlights.kt'
    find "$MAIN/filter" -name '*.kt' 2>/dev/null
    find "$MAIN/m3u" -name '*.kt' 2>/dev/null
    echo "$MAIN/LiveTvModels.kt"
    echo "$MAIN/../player/PlaybackDrm.kt"
    echo "$MAIN/multiview/LiveTvMultiviewModel.kt"
    echo "$MAIN/multiview/LiveTvMultiviewLayout.kt"
    echo "$MAIN/LiveTvParental.kt"
    echo "$MAIN/LiveTvReminders.kt"
    echo "$MAIN/LiveTvGuideTimeline.kt"
    echo "$MAIN/LiveTvEpg.kt"
    echo "$MAIN/LiveTvEpisodeLabel.kt"
    echo "$ROOT/composeApp/src/commonTest/kotlin/com/nuvio/app/features/livetv/LiveTvEpgAssignmentTest.kt"
    echo "$ROOT/composeApp/src/commonTest/kotlin/com/nuvio/app/features/livetv/LiveTvEpisodeLabelTest.kt"
    echo "$MAIN/LiveTvCustomGroupOrdering.kt"
    echo "$ROOT/composeApp/src/commonTest/kotlin/com/nuvio/app/features/livetv/LiveTvCustomGroupOrderingTest.kt"
    echo "$ROOT/composeApp/src/commonTest/kotlin/com/nuvio/app/features/livetv/LiveTvGuideTimelineTest.kt"
    echo "$ROOT/composeApp/src/commonTest/kotlin/com/nuvio/app/features/livetv/LiveTvReminderNotificationTest.kt"
    echo "$MAIN/LiveTvChannelRefresh.kt"
    echo "$MAIN/recording/LiveTvRecordingModel.kt"
    echo "$MAIN/recording/LiveTvSeriesSchedule.kt"
    echo "$ROOT/composeApp/src/commonTest/kotlin/com/nuvio/app/features/livetv/recording/LiveTvRecordingModelTest.kt"
    echo "$ROOT/composeApp/src/commonTest/kotlin/com/nuvio/app/features/livetv/recording/LiveTvSeriesScheduleTest.kt"
    echo "$ROOT/composeApp/src/commonTest/kotlin/com/nuvio/app/features/livetv/LiveTvChannelRefreshTest.kt"
    echo "$MAIN/LiveTvTitleMarks.kt"
    echo "$MAIN/LiveTvPlaylistBody.kt"
    echo "$MAIN/LiveTvTidyLink.kt"
    echo "$WORK/LiveTvRecordingScheduleModel.kt"
    for dir in "${TEST_DIRS[@]}"; do find "$dir" -name '*.kt' 2>/dev/null; done
    echo "$ROOT/composeApp/src/commonTest/kotlin/com/nuvio/app/features/livetv/LiveTvPlaylistFetchTest.kt"
    echo "$STUBS/kotlin-test.kt"
    echo "$WORK/LiveTvSportsSettings.kt"
    [ -n "${EXTRA_KT:-}" ] && echo "$EXTRA_KT"
)

"$JAVA" -cp "$COMPILER" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib -classpath "$CP" -nowarn -Xallow-kotlin-package -d "$OUT/main" "${FILES[@]}" 2>&1 \
    | grep -vE "^WARNING|^$" \
    | grep -vE "'serializer'|cannot infer type for type parameter '[RT]'" \
    | sed "s|$ROOT/||" >&2
if [ ! -d "$OUT/main" ]; then
    echo "compile produced nothing" >&2
    exit 2
fi

# The runner itself, compiled against what it will reflect over.
"$JAVA" -cp "$COMPILER" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib -classpath "$CP:$OUT/main" -nowarn -Xallow-kotlin-package -d "$OUT/runner" \
    "$STUBS/test-runner.kt" "$STUBS/kotlin-test.kt" 2>&1 | grep -vE "^WARNING|^$" >&2

exec "$JAVA" -cp "$OUT/main:$OUT/runner:$CP" testrunner.Test_runnerKt ${FILTER:+"$FILTER"}
