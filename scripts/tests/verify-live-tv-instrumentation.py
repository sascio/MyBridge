#!/usr/bin/env python3
"""Fail closed if the emulator task succeeded without executing the fixture tests."""
import glob
import re
import sys
from xml.etree import ElementTree

EXPECTED = {
    "playlistLoadsAndTwoChannelsPlayInTheRealPlayerSurface",
    "alternateCatalogueFormatsImportAndPlayWithTheirHeaders",
    "referenceCategoryChipsAndInlineSportsKeepAdvancedActionsReachable",
    "whiteThemeSectionTabsAndFreshMultiviewShortcutAreUsable",
    "addonChannelsLoadAcrossPagesStayVisibleOnFailureAndTuneWithHeaders",
    "kodiClearKeyPlaylistDecodesProtectedVideo",
    "sportsSettingsUpdateTheRealSportsRepository",
    "multiviewChangesLayoutAndAudioWithoutLosingATileAfterRemoval",
    "customGroupCanShowAChannelFromAHiddenProviderGroup",
    "guideNavigatesToFutureListingsAndOpensProgrammeDetails",
    "unmatchedChannelCanUseAManualGuideAndResetIt",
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
PROVIDER_CLASS = "com.nuvio.android.LiveTvProviderPlaybackTest"
PROVIDER_EXPECTED = {"publicPlaylistImportsAndPlaysInTheRealAppSurface"}
PROVIDER_OUTCOMES = (
    "Provider import did not return channels: timeout", "Provider import did not return channels: TLS",
    "Provider import did not return channels: DNS", "Provider import did not return channels: HTTP access refused",
    "Provider import did not return channels: HTML instead of playlist",
    "Provider import did not return channels: no playable channel list returned",
    "Imported channels were not available in the Live TV UI",
    "Imported channels appeared, but no tested stream decoded video",
)


def main(root, provider=False):
    fixture_class, expected = (PROVIDER_CLASS, PROVIDER_EXPECTED) if provider else (CLASS, EXPECTED)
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
            if case.get("classname") != fixture_class or case.get("name") not in expected:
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
                detail = problem.get("message", "") + "\n" + (problem.text or "")
                for pattern, diagnosis in (
                    (r"no nodes|could not find any node", "selector matched no composed node"),
                    (r"more than one node|but found .{0,5}[2-9][0-9]*.{0,5} nodes", "selector matched multiple nodes"),
                    (r"not displayed|not placed", "selected node was not displayed"),
                    (r"does not have.*(?:action|semantics)", "selected node lacked the requested action"),
                ):
                    if re.search(pattern, detail, flags=re.IGNORECASE):
                        print(f"::error title=Live TV fixture::{name}: {diagnosis}")
                        break
                if provider:
                    for reason in PROVIDER_OUTCOMES:
                        if reason in detail:
                            print(f"::error title=Live TV provider::{reason}")
                            break
                not_passed.add(name)
                break
            else:
                passed.add(name)
    missing = expected - passed - not_passed
    if missing:
        print("::error title=Live TV fixture::Missing passed tests: " + ", ".join(sorted(missing)))
        return 1
    if not_passed:
        return 1
    print(f"::notice title=Live TV fixture::Verified {len(passed)} expected instrumented tests passed")
    return 0


if __name__ == "__main__":
    args = [arg for arg in sys.argv[1:] if arg != "--provider"]
    sys.exit(main(args[0] if args else "androidApp/build/outputs/androidTest-results/connected", provider="--provider" in sys.argv))
