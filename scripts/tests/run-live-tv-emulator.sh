#!/usr/bin/env bash
# The emulator action runs each input line in a separate shell. Keep status and
# evidence collection in this single script so a failure is never masked.
set -uo pipefail
log_file="${RUNNER_TEMP:-/tmp}/live-tv-fixture-gradle.log"
if [[ -n "${LIVE_TV_PROVIDER_URL:-}" ]]; then
    if [[ ! "$LIVE_TV_PROVIDER_URL" =~ ^https://[A-Za-z0-9.-]+(/[A-Za-z0-9._~/%-]*)?$ ]]; then
        echo '::error title=Live TV provider::Supply a public HTTPS URL without user info, query credentials, or fragments.'
        exit 2
    fi
    ./gradlew :androidApp:connectedFullDebugAndroidTest \
        -Pnuvio.android.distribution=full \
        -Pandroid.testInstrumentationRunnerArguments.class=com.nuvio.android.LiveTvProviderPlaybackTest \
        "-Pandroid.testInstrumentationRunnerArguments.liveTvPublicPlaylist=$LIVE_TV_PROVIDER_URL" \
        --stacktrace
    status=$?
    report_status=0
    python3 scripts/tests/verify-live-tv-instrumentation.py --provider || report_status=$?
    if (( status == 0 )); then status=$report_status; fi
    exit "$status"
fi
./gradlew :androidApp:connectedFullDebugAndroidTest \
    -Pnuvio.android.distribution=full \
    -Pandroid.testInstrumentationRunnerArguments.class=com.nuvio.android.LiveTvFixturePlaybackTest \
    --stacktrace 2>&1 | tee "$log_file"
status=${PIPESTATUS[0]}
gradle_status=$status
report_status=0
python3 scripts/tests/verify-live-tv-instrumentation.py || report_status=$?
if (( status == 0 )); then
    status=$report_status
fi
mkdir -p emulator-evidence
adb pull /sdcard/Pictures/StreamBridgeLiveTvFixture/. emulator-evidence/ || true
if (( status == 0 )); then
    for screenshot in channels.png player-news.png player-sport.png sports-settings.png recording-hls.png guide-programme-details.png multiview-audio-layout.png addon-channel-player.png; do
        if [[ ! -s "emulator-evidence/$screenshot" ]]; then
            echo "::error title=Live TV fixture::Missing screenshot: $screenshot"
            status=1
        fi
    done
fi
if (( gradle_status != 0 )); then
    # Expose actionable compiler/build failures without dumping arbitrary logs or
    # playlist URLs into check annotations. Full logs stay in Actions.
    python3 - "$log_file" <<'PY'
import re
import sys
from pathlib import Path
lines = Path(sys.argv[1]).read_text(errors="replace").splitlines()
patterns = (r"^e: (file:|/)", r"^Execution failed for task ", r"^\* What went wrong:",
            r"^> Task .* FAILED$", r"^BUILD FAILED")
selected = [line[:700] for line in lines if any(re.search(pattern, line) for pattern in patterns)]
for line in selected[:20]:
    escaped = line.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
    print(f"::error title=Live TV fixture::{escaped}")
if not selected:
    print("::error title=Live TV fixture::Gradle fixture failed without a recognized compiler diagnostic; inspect the Actions log or test report.")
PY
fi
exit "$status"
