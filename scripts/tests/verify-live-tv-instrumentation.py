#!/usr/bin/env python3
"""Fail closed if the emulator task succeeded without executing the fixture tests."""
import glob
import re
import sys
from xml.etree import ElementTree

EXPECTED = {
    "playlistLoadsAndTwoChannelsPlayInTheRealPlayerSurface",
    "addonChannelsLoadAcrossPagesStayVisibleOnFailureAndTuneWithHeaders",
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
    not_passed = set()
    for path in paths:
        try:
            suite = ElementTree.parse(path).getroot()
        except (ElementTree.ParseError, OSError) as error:
            print(f"::error title=Live TV fixture::Could not read test report: {error}")
            return 1
        for case in suite.iter("testcase"):
            if case.get("classname") != CLASS or case.get("name") not in EXPECTED:
                continue
            name = case.get("name")
            for tag in ("failure", "error", "skipped"):
                problem = case.find(tag)
                if problem is None:
                    continue
                # The method is in EXPECTED; report only the frame and kind, never test
                # parameters, provider URLs, or exception messages from a fixture.
                frame = re.search(r"\(LiveTvFixturePlaybackTest\.kt:(\d+)\)", problem.text or "")
                location = f" at LiveTvFixturePlaybackTest.kt:{frame.group(1)}" if frame else ""
                print(f"::error title=Live TV fixture::Test did not pass: {name} ({tag}){location}")
                not_passed.add(name)
                break
            else:
                passed.add(name)
    missing = EXPECTED - passed - not_passed
    if missing:
        print("::error title=Live TV fixture::Missing passed tests: " + ", ".join(sorted(missing)))
        return 1
    if not_passed:
        return 1
    print(f"::notice title=Live TV fixture::Verified {len(passed)} expected instrumented tests passed")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "androidApp/build/outputs/androidTest-results/connected"))
