#!/usr/bin/env python3
"""Fail closed if the emulator task succeeded without executing the fixture tests."""
import glob
import sys
from xml.etree import ElementTree

EXPECTED = {
    "playlistLoadsAndTwoChannelsPlayInTheRealPlayerSurface",
    "sportsSettingsUpdateTheRealSportsRepository",
    "multiviewChangesLayoutAndAudioWithoutLosingATileAfterRemoval",
    "customGroupCanShowAChannelFromAHiddenProviderGroup",
    "guideNavigatesToFutureListingsAndOpensProgrammeDetails",
    "hlsRecordingSavesSegmentsAndPlaysTheLocalRecording",
    "scheduledRecordingStartsForItsOwnerAfterProfileSwitch",
    "stoppingLiveHlsSealsAPlayablePlaylist",
    "interruptedWindowKeepsASealedPartAndStartsASeparateCapture",
    "savingAnArchiveCapturesTheReplayInsteadOfTheLiveChannel",
    "extensionlessMislabelledHlsIsRecordedAsSegments",
    "encryptedHlsUsesSequenceIvAndStoresOnlyPlayableMedia",
    "lowLatencyWindowSkipsIncompletePartsAndRecoversAByteRange",
    "manualTimeWindowStopsAtItsEndAndCanBeRemoved",
    "repeatingRecordingQueuesItsNextOccurrenceFromTheBackgroundEntryPoint",
    "seriesRuleSchedulesNewEpisodesAndCancellationRemovesFutureOccurrences",
}
CLASS = "com.nuvio.android.LiveTvFixturePlaybackTest"


def main(root):
    paths = glob.glob(f"{root}/**/TEST-*.xml", recursive=True)
    passed = set()
    for path in paths:
        try:
            suite = ElementTree.parse(path).getroot()
        except (ElementTree.ParseError, OSError) as error:
            print(f"::error title=Live TV fixture::Could not read test report: {error}")
            return 1
        for case in suite.iter("testcase"):
            if case.get("classname") != CLASS or case.get("name") not in EXPECTED:
                continue
            if any(case.find(tag) is not None for tag in ("failure", "error", "skipped")):
                print(f"::error title=Live TV fixture::Test did not pass: {case.get('name')}")
                return 1
            passed.add(case.get("name"))
    missing = EXPECTED - passed
    if missing:
        print("::error title=Live TV fixture::Missing passed tests: " + ", ".join(sorted(missing)))
        return 1
    print(f"::notice title=Live TV fixture::Verified {len(passed)} expected instrumented tests passed")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "androidApp/build/outputs/androidTest-results/connected"))
