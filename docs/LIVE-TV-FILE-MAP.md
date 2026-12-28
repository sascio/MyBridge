# Live TV source-to-target inventory

This inventory pins the inspected source tree to `54951ad0aca957299fea1d38f13b76e08097ff60` and the target baseline to `329c993`. Source paths are relative to the Live TV module; target paths are relative to `composeApp/src/commonMain/kotlin/com/nuvio/app/features/livetv/` unless noted. This is an inventory and a working checklist, not evidence of feature parity. Candidate names do not imply matching behavior, navigation, persistence or tests. Every applicable row remains open until reviewed and verified on both platforms.

## Feature and interaction checklist

| Feature | Source areas | Target candidates | Status |
|---|---|---|---|
| App entry, navigation, back stack and lifecycle | `ui, startup, home; navigation host` | `LiveTvScreen, app navigation and destinations` | Partial; inspect all entry points and profile transitions. |
| Source add/edit/remove/reorder, per-profile visibility | `data, model, ui settings` | `LiveTvRepository, LiveTvStorage, LiveTvScreen` | Partial; source visibility/reorder and UI parity unverified. |
| URL, local file and portal import; credential handling | `data/M3uParser, model, stalker, settings` | `m3u, LiveTvPlaylistFilePicker, LiveTvPortalProviders` | Partial; generic real-provider behavior unverified. |
| Redirects, cookies, user agents, headers, body encoding, TLS and retries | `data/ForkHttp, ForkDns, ForgivingTls, M3uParser` | `LiveTvPlaylistHttp, LiveTvPlaylistBody, LiveTvStreamHeaders` | Partial; cross-platform tests and safe transport policy required. |
| Relative stream/logo/guide links, metadata, HLS and DRM | `data/M3uParser, model, player` | `m3u, LiveTvPlaylistLinks, LiveTvStreamHeaders` | Partial; playback and provider compatibility unverified. |
| EPG sources, XMLTV, incremental caching and synchronization | `data/EpgDatabase, XmltvParser, LiveTvRepository` | `LiveTvEpg, LiveTvCache, LiveTvRepository` | Partial; storage scale and synchronization behavior unverified. |
| Channel browsing, grouped sources, custom names and numbers | `ui guide, data preferences, model` | `LiveTvScreen, LiveTvGuide, filter` | Partial; complete settings and interactions not established. |
| Search, favorites, history, hidden groups/tags and recovery | `ui search, data preferences and repository` | `LiveTvScreen, filter, recovery, LiveTvRepository` | Partial; playlist visibility and keep exceptions need wiring. |
| Guide layout, time navigation, information/actions and overlay | `ui/LiveTvGuideScreen, LiveTvOverlayMode` | `LiveTvGuide, LiveTvEpgUi, LiveTvScreen` | Partial; focus, overlay and interaction parity unverified. |
| Logos, artwork, poster resolution and metadata | `data/LogoLibrary, LiveTvPosterResolver, ui` | `LiveTvScreen and channel logo fields` | Partial; resolver, corpus, artwork choices and UI unverified. |
| Player controls, tracks, information, sleep and channel zapping | `ui/LiveTvPlayerScreen, LiveTvPlayerPanel, player` | `player destination and PlatformPlayerSurface` | Partial; dedicated live controls and actual playback unverified. |
| HLS/transport repair, captioning, frame rate and timeshift | `player, thumbs` | `player/LiveFrameRate and platform player` | Partial; platform parity and retained buffers not established. |
| Catch-up templates, source alternatives and playback | `data/CatchupUrlBuilder, ui player` | `LiveTvCatchup, LiveTvCatchupAlternatives, player destination` | Partial; alternative retries and real providers need integration. |
| Add-on catalogs, guide matching, source toggles and tune-in | `data/AddonChannelRepository, player resolver` | `addon, LiveTvRepository` | Partial; per-source failure and player paths require device tests. |
| Multiview picker, queues, controls, audio and decoder recovery | `multiview` | `multiview and app destination` | Partial; real concurrent playback and controls unverified. |
| Recording capture and local playback | `record/LiveTvRecorder, RecordingStorage, RecordingsScreen` | `recording and downloads adapters` | Incomplete; partial-file playback and profile isolation unresolved. |
| Schedules, series, repeat rules, alarms and background service | `record/LiveTvRecordingScheduler, LiveTvRecordingService` | `recording and app runtime tick` | Incomplete; background execution and cold-start scheduling unresolved. |
| Recording remote storage and network streaming | `record/SmbRecording, LiveTvRecordingServer` | `recording` | Not integrated; requires platform and security design. |
| Programme reminders and notifications | `reminders, ui, calendar, sports` | `LiveTvReminders, LiveTvReminderHost` | Partial; background notifications and sports behavior missing. |
| Parental settings, session unlock and playback gates | `parental, data preferences, ui` | `LiveTvParental, LiveTvPinDialog, app destinations` | Partial; every launch path and profile transition need testing. |
| Sports feeds, cache, catalog and region | `sports feeds, catalog, repository` | `sports, LiveTvSports` | Partial; current integration is a subset of sources. |
| Sports event matching and channel fixes | `sports matcher, picked channels, network links` | `sports/LiveTvSportsMatcher and helpers` | Partial; fixing, picking, persistence and real data verification missing. |
| Sports pages, event details, teams, standings and picker | `sports screens, picker, tables and design` | `sports/LiveTvSportsScreen` | Incomplete; reference interactions, layout and data breadth not established. |
| Sports reminders, scoring alerts, auto-switch and score delay | `sports host, score delay, settings` | `sports helpers, LiveTvSportsScreen` | Incomplete; timers, overlays and playback wiring missing. |
| Calendar, airing, follow, recording and reminders | `calendar` | `calendar/LiveTvCalendarAirTimes` | Incomplete; screen, repositories and navigation absent. |
| Settings, search, layout, DNS, source and storage dialogs | `ui settings, external settings content` | `LiveTvScreen and settings destination` | Incomplete; comprehensive settings UI and persistence absent. |
| Home rows, TV launcher cards and remote input | `home, external navigation` | `app home and LiveTvScreen` | Partial; platform-specific applicability and UX need investigation. |
| Drive/cloud backup, phone transfer, diagnostics | `sync, crash` | `app settings and sync` | Incomplete; platform and security design needed. |
| Branding, external app icons and nonportable TV APIs | `branding, Android resources` | `StreamBridge branding and native integrations` | Adapt behaviors only where applicable; never transplant branding. |

## Module file inventory

Every one of the 196 source-module Kotlin files has a row below. Symbol counts come from declaration scanning, including nested/private declarations. Candidate matching is deliberately conservative; a missing candidate can still be implemented under a different name.

| Source module file | Declarations scanned | Target candidate / action |
|---|---:|---|
| `branding/IptvIconActivities.kt` | 6 | StreamBridge branding (adapt behavior; do not copy identities) |
| `branding/IptvIconResources.kt` | 6 | StreamBridge branding (adapt behavior; do not copy identities) |
| `branding/LiveTvBranding.kt` | 2 | StreamBridge branding (adapt behavior; do not copy identities) |
| `calendar/CalendarBuildWork.kt` | 3 | No direct target identified |
| `calendar/CalendarDetailExtras.kt` | 13 | No direct target identified |
| `calendar/CalendarEntryPoint.kt` | 7 | No direct target identified |
| `calendar/CalendarGuideWork.kt` | 2 | No direct target identified |
| `calendar/CalendarHomeFeed.kt` | 15 | No direct target identified |
| `calendar/CalendarLists.kt` | 7 | No direct target identified |
| `calendar/CalendarLiveBell.kt` | 2 | No direct target identified |
| `calendar/CalendarLiveMenu.kt` | 17 | No direct target identified |
| `calendar/CalendarModels.kt` | 31 | calendar/LiveTvCalendarAirTimes.kt (candidate; verify) |
| `calendar/CalendarNav.kt` | 2 | No direct target identified |
| `calendar/CalendarRepository.kt` | 102 | No direct target identified |
| `calendar/CalendarScreen.kt` | 56 | No direct target identified |
| `calendar/CalendarSources.kt` | 35 | No direct target identified |
| `calendar/CalendarViewModel.kt` | 25 | No direct target identified |
| `crash/AddFromPhoneServer.kt` | 21 | No direct target identified |
| `crash/CrashCatcher.kt` | 31 | No direct target identified |
| `crash/CrashReportActivity.kt` | 6 | No direct target identified |
| `crash/PhoneInputServer.kt` | 10 | No direct target identified |
| `crash/ReportServer.kt` | 10 | No direct target identified |
| `crash/RestoreFromPhoneServer.kt` | 16 | No direct target identified |
| `data/AddonChannelRepository.kt` | 9 | addon/AddonChannelLoader.kt; addon/AddonChannelMerge.kt (candidate; verify) |
| `data/AddonGuideInfo.kt` | 7 | addon/AddonChannelModels.kt; LiveTvEpg.kt (candidate; verify) |
| `data/BackgroundWork.kt` | 10 | LiveTvBackgroundWork.kt (candidate; verify) |
| `data/BoundedCache.kt` | 1 | No direct target identified |
| `data/CatchupUrlBuilder.kt` | 15 | LiveTvCatchup.kt; LiveTvCatchupAlternatives.kt (candidate; verify) |
| `data/ChannelDisplayChanges.kt` | 2 | filter/ChannelDisplayOverrides.kt; filter/ChannelDisplayOverridesCodec.kt (candidate; verify) |
| `data/EpgDatabase.kt` | 63 | LiveTvCache.kt; LiveTvEpg.kt (candidate; verify) |
| `data/ForgivingTls.kt` | 4 | No direct target identified |
| `data/ForkDns.kt` | 17 | No direct target identified |
| `data/ForkHttp.kt` | 2 | No direct target identified |
| `data/LiveTv247Matcher.kt` | 17 | LiveTv247Matcher.kt; sports/LiveTvSportsMatcher.kt (name match only; verify) |
| `data/LiveTvChannelStore.kt` | 8 | LiveTvCache.kt; recovery/LostChannels.kt (candidate; verify) |
| `data/LiveTvPosterResolver.kt` | 39 | No direct target identified |
| `data/LiveTvPosterStore.kt` | 5 | No direct target identified |
| `data/LiveTvPreferences.kt` | 144 | LiveTvStorage.kt; LiveTvModels.kt (candidate; verify) |
| `data/LiveTvRepository.kt` | 205 | LiveTvRepository.kt; LiveTvPortalProviders.kt; LiveTvChannelRefresh.kt (candidate; verify) |
| `data/LogoLibrary.kt` | 14 | No direct target identified |
| `data/M3uParser.kt` | 12 | m3u/M3uParser.kt; m3u/M3uAttributes.kt; m3u/M3uDrm.kt (candidate; verify) |
| `data/ProgrammeIdentityPool.kt` | 2 | No direct target identified |
| `data/RenamedChannels.kt` | 3 | No direct target identified |
| `data/SqliteCompact.kt` | 4 | No direct target identified |
| `data/VpnReportLines.kt` | 3 | No direct target identified |
| `data/XmltvParser.kt` | 20 | LiveTvEpg.kt (candidate; verify) |
| `data/ZoneFinder.kt` | 6 | LiveTvZoneFinder.kt (candidate; verify) |
| `home/HomeRowChannels.kt` | 5 | No direct target identified |
| `home/LauncherCards.kt` | 47 | No direct target identified |
| `home/LauncherImages.kt` | 17 | No direct target identified |
| `home/LauncherText.kt` | 9 | No direct target identified |
| `home/LiveTvHomeItemMenu.kt` | 0 | No direct target identified |
| `home/LiveTvHomeLinks.kt` | 0 | No direct target identified |
| `home/LiveTvHomeProvider.kt` | 0 | No direct target identified |
| `home/LiveTvHomeRow.kt` | 12 | No direct target identified |
| `home/LiveTvHomeRowViewModel.kt` | 3 | No direct target identified |
| `home/LiveTvLauncherRows.kt` | 25 | No direct target identified |
| `home/LiveTvTonightScreen.kt` | 0 | No direct target identified |
| `model/LiveSmoothness.kt` | 5 | No direct target identified |
| `model/LiveTvGroupTags.kt` | 9 | filter/LiveTvGroupTags.kt (candidate; verify) |
| `model/LiveTvModels.kt` | 64 | LiveTvModels.kt (candidate; verify) |
| `model/PlaylistAddressInput.kt` | 2 | LiveTvTidyLink.kt (candidate; verify) |
| `model/PlaylistServerChanges.kt` | 5 | No direct target identified |
| `multiview/LiveTvMediaSourceBuilder.kt` | 7 | No direct target identified |
| `multiview/MultiviewDecoderReport.kt` | 5 | No direct target identified |
| `multiview/MultiviewDesign.kt` | 8 | No direct target identified |
| `multiview/MultiviewPicker.kt` | 36 | No direct target identified |
| `multiview/MultiviewPlaybackSession.kt` | 44 | No direct target identified |
| `multiview/MultiviewQueue.kt` | 4 | No direct target identified |
| `multiview/MultiviewScreen.kt` | 17 | multiview/LiveTvMultiviewScreen.kt (candidate; verify) |
| `multiview/MultiviewSessionCore.kt` | 37 | multiview/LiveTvMultiviewModel.kt; multiview/LiveTvMultiviewRepository.kt (candidate; verify) |
| `multiview/MultiviewSourcePolicy.kt` | 4 | No direct target identified |
| `multiview/MultiviewUiPolicy.kt` | 13 | No direct target identified |
| `multiview/MultiviewViewModel.kt` | 5 | multiview/LiveTvMultiviewScreen.kt; multiview/LiveTvMultiviewRepository.kt (name match only; verify) |
| `ondemand/ManageVodGroupsPanel.kt` | 14 | No direct target identified |
| `ondemand/OnDemandDatabase.kt` | 65 | No direct target identified |
| `ondemand/OnDemandHome.kt` | 11 | LiveTvOnDemand.kt (name match only; verify) |
| `ondemand/OnDemandHomeScreen.kt` | 17 | LiveTvOnDemand.kt (name match only; verify) |
| `ondemand/OnDemandPlay.kt` | 6 | LiveTvOnDemand.kt (name match only; verify) |
| `ondemand/OnDemandProviderDialog.kt` | 2 | No direct target identified |
| `ondemand/OnDemandRepository.kt` | 61 | LiveTvOnDemand.kt (candidate; verify) |
| `ondemand/OnDemandScreen.kt` | 0 | LiveTvScreen.kt; LiveTvOnDemand.kt (candidate; verify) |
| `ondemand/OnDemandSearch.kt` | 4 | No direct target identified |
| `ondemand/OnDemandSeeAll.kt` | 2 | No direct target identified |
| `ondemand/OnDemandStreams.kt` | 17 | No direct target identified |
| `ondemand/OnDemandViewModel.kt` | 71 | LiveTvOnDemand.kt (name match only; verify) |
| `ondemand/VodSortPicker.kt` | 4 | No direct target identified |
| `parental/ParentalControls.kt` | 6 | LiveTvParental.kt; LiveTvParentalAndRemindersRepository.kt (candidate; verify) |
| `player/AddonChannelStreamResolver.kt` | 2 | addon/AddonChannelStreamResolver.kt (candidate; verify) |
| `player/HlsPieces.kt` | 25 | No direct target identified |
| `player/LiveCaptions.kt` | 51 | No direct target identified |
| `player/LiveFrameRate.kt` | 8 | player/LiveFrameRate.kt (candidate; verify) |
| `player/LiveHlsRepair.kt` | 8 | No direct target identified |
| `player/LiveHttp.kt` | 3 | No direct target identified |
| `player/LivePictureShape.kt` | 11 | No direct target identified |
| `player/LiveStreamFormats.kt` | 5 | No direct target identified |
| `player/LiveTvPlaybackController.kt` | 108 | No direct target identified |
| `player/LiveTvPlayerHooks.kt` | 6 | No direct target identified |
| `player/LiveTvTimeshift.kt` | 17 | No direct target identified |
| `player/TsSegmenter.kt` | 13 | No direct target identified |
| `profile/ProfileMatchMirror.kt` | 1 | No direct target identified |
| `record/LiveTvNotice.kt` | 4 | No direct target identified |
| `record/LiveTvRecorder.kt` | 40 | recording/LiveTvRecorder.kt (candidate; verify) |
| `record/LiveTvRecording.kt` | 4 | recording/LiveTvRecordingModel.kt (candidate; verify) |
| `record/LiveTvRecordingScheduler.kt` | 65 | recording/LiveTvRecordingScheduleModel.kt; recording/LiveTvRecorder.kt (candidate; verify) |
| `record/LiveTvRecordingServer.kt` | 8 | recording/LiveTvRecordingsScreen.kt (name match only; verify) |
| `record/LiveTvRecordingService.kt` | 7 | No direct target identified |
| `record/ManualRecordingDialog.kt` | 11 | No direct target identified |
| `record/RecordingLaunch.kt` | 6 | No direct target identified |
| `record/RecordingShows.kt` | 15 | recording/LiveTvRecordingsScreen.kt (name match only; verify) |
| `record/RecordingStorage.kt` | 26 | No direct target identified |
| `record/RecordingsScreen.kt` | 38 | recording/LiveTvRecordingsScreen.kt (candidate; verify) |
| `record/SmbRecording.kt` | 32 | recording/LiveTvRecordingsScreen.kt (name match only; verify) |
| `reminders/LiveTvReminderHost.kt` | 6 | LiveTvReminderHost.kt; LiveTvReminders.kt (candidate; verify) |
| `sports/ChannelPickerSearch.kt` | 2 | No direct target identified |
| `sports/SportsAddonSource.kt` | 48 | sports/LiveTvSportsAddonSource.kt (name match only; verify) |
| `sports/SportsCatalog.kt` | 26 | sports/LiveTvSportsCatalog.kt (name match only; verify) |
| `sports/SportsChannelRegion.kt` | 11 | sports/LiveTvSportsChannelRegion.kt (name match only; verify) |
| `sports/SportsDesign.kt` | 33 | No direct target identified |
| `sports/SportsDiskCache.kt` | 2 | No direct target identified |
| `sports/SportsEventCodec.kt` | 7 | sports/LiveTvSportsEventCodec.kt (name match only; verify) |
| `sports/SportsExtras.kt` | 29 | sports/LiveTvSportsExtras.kt (name match only; verify) |
| `sports/SportsFeedCache.kt` | 3 | sports/LiveTvSportsFeedCache.kt (name match only; verify) |
| `sports/SportsFeeds.kt` | 134 | sports/LiveTvSportsFeeds.kt (name match only; verify) |
| `sports/SportsGameExtras.kt` | 15 | No direct target identified |
| `sports/SportsGameStrip.kt` | 13 | No direct target identified |
| `sports/SportsHighlights.kt` | 37 | No direct target identified |
| `sports/SportsHost.kt` | 14 | No direct target identified |
| `sports/SportsLeagueNetworks.kt` | 11 | No direct target identified |
| `sports/SportsLogoImage.kt` | 3 | No direct target identified |
| `sports/SportsMatcher.kt` | 90 | sports/LiveTvSportsMatcher.kt; LiveTv247Matcher.kt (name match only; verify) |
| `sports/SportsModels.kt` | 28 | sports/LiveTvSportsModels.kt; LiveTvModels.kt (name match only; verify) |
| `sports/SportsMyTeams.kt` | 16 | No direct target identified |
| `sports/SportsPageLists.kt` | 9 | sports/LiveTvSportsPageLists.kt (name match only; verify) |
| `sports/SportsPickedChannels.kt` | 7 | sports/LiveTvSportsPickedChannels.kt (name match only; verify) |
| `sports/SportsPicker.kt` | 16 | No direct target identified |
| `sports/SportsPins.kt` | 3 | sports/LiveTvSportsPins.kt (name match only; verify) |
| `sports/SportsPlaybackPolicy.kt` | 3 | sports/LiveTvSportsPlaybackPolicy.kt (name match only; verify) |
| `sports/SportsPlayers.kt` | 13 | sports/LiveTvSportsPlayers.kt (name match only; verify) |
| `sports/SportsPreGame.kt` | 7 | sports/LiveTvSportsPreGame.kt (name match only; verify) |
| `sports/SportsRecord.kt` | 10 | sports/LiveTvSportsRecord.kt; recording/LiveTvRecorder.kt (name match only; verify) |
| `sports/SportsRepository.kt` | 146 | LiveTvSports.kt (candidate; verify) |
| `sports/SportsRows.kt` | 9 | sports/LiveTvSportsRows.kt (name match only; verify) |
| `sports/SportsScoreDelay.kt` | 8 | sports/LiveTvSportsScoreDelay.kt (name match only; verify) |
| `sports/SportsScreen.kt` | 52 | sports/LiveTvSportsScreen.kt (candidate; verify) |
| `sports/SportsStandings.kt` | 40 | sports/LiveTvSportsStandings.kt (name match only; verify) |
| `sports/SportsTables.kt` | 26 | No direct target identified |
| `sports/SportsTvListings.kt` | 17 | No direct target identified |
| `sports/SportsUi.kt` | 8 | No direct target identified |
| `sports/SportsViewModel.kt` | 18 | No direct target identified |
| `sports/SportsWatchLaunch.kt` | 13 | No direct target identified |
| `sports/SportsWatchPolicy.kt` | 22 | sports/LiveTvSportsWatchPolicy.kt (name match only; verify) |
| `sports/SportsWatchSelection.kt` | 2 | No direct target identified |
| `sports/SportsWatchViewModel.kt` | 9 | No direct target identified |
| `sports/TeamColors.kt` | 17 | sports/LiveTvSportsTeamColors.kt (candidate; verify) |
| `sports/TeamPickerSearch.kt` | 1 | sports/LiveTvSportsPickerSearch.kt (name match only; verify) |
| `stalker/StalkerGateway.kt` | 28 | No direct target identified |
| `stalker/StalkerMediaPolicy.kt` | 11 | No direct target identified |
| `stalker/StalkerMimeProbe.kt` | 7 | No direct target identified |
| `startup/AppSettled.kt` | 4 | No direct target identified |
| `startup/LiveTvStartup.kt` | 16 | No direct target identified |
| `sync/CloudSyncHost.kt` | 3 | No direct target identified |
| `sync/LiveTvCloudSync.kt` | 49 | No direct target identified |
| `sync/LiveTvDriveSync.kt` | 43 | No direct target identified |
| `sync/SyncParts.kt` | 13 | No direct target identified |
| `thumbs/LiveTvSeekThumbs.kt` | 7 | No direct target identified |
| `thumbs/SeekThumbPreview.kt` | 3 | No direct target identified |
| `thumbs/SeekThumbSettings.kt` | 6 | No direct target identified |
| `thumbs/SeekThumbs.kt` | 50 | No direct target identified |
| `thumbs/SeekThumbsHls.kt` | 21 | No direct target identified |
| `ui/BackupChannelMenu.kt` | 1 | No direct target identified |
| `ui/ChannelKeyLookup.kt` | 4 | No direct target identified |
| `ui/GuideGearPanel.kt` | 8 | No direct target identified |
| `ui/GuidePrograms.kt` | 1 | No direct target identified |
| `ui/GuideRowStrip.kt` | 9 | No direct target identified |
| `ui/KeepScreenAwake.kt` | 4 | No direct target identified |
| `ui/LeftToTop.kt` | 1 | No direct target identified |
| `ui/LivePosterImage.kt` | 1 | No direct target identified |
| `ui/LiveTvChannelVisibility.kt` | 5 | filter/LiveTvChannelVisibility.kt (candidate; verify) |
| `ui/LiveTvComponents.kt` | 65 | No direct target identified |
| `ui/LiveTvGearPanel.kt` | 16 | No direct target identified |
| `ui/LiveTvGuideBack.kt` | 1 | No direct target identified |
| `ui/LiveTvGuideScreen.kt` | 96 | LiveTvScreen.kt; LiveTvGuide.kt; LiveTvEpgUi.kt (candidate; verify) |
| `ui/LiveTvLoadingHost.kt` | 8 | No direct target identified |
| `ui/LiveTvOverlayMode.kt` | 33 | No direct target identified |
| `ui/LiveTvPlayerPanel.kt` | 27 | No direct target identified |
| `ui/LiveTvPlayerScreen.kt` | 25 | sports/LiveTvSportsPlayers.kt (name match only; verify) |
| `ui/LiveTvSearch.kt` | 24 | LiveTvScreen.kt (candidate; verify) |
| `ui/LiveTvSettingsScreen.kt` | 0 | sports/LiveTvSportsSettings.kt (name match only; verify) |
| `ui/LiveTvSettingsViewModel.kt` | 53 | LiveTvRepository.kt; LiveTvStorage.kt (candidate; verify) |
| `ui/LiveTvViewModel.kt` | 144 | LiveTvRepository.kt; LiveTvModels.kt (candidate; verify) |
| `ui/LoadReportDialog.kt` | 1 | No direct target identified |
| `ui/OnScreenClock.kt` | 1 | No direct target identified |
| `ui/RemoteButtonTester.kt` | 2 | No direct target identified |
| `ui/SearchResultCard.kt` | 2 | No direct target identified |
| `ui/SideMenuFit.kt` | 1 | No direct target identified |

## Outside-module entry points and resources

- Navigation host: guide, recordings, sports and calendar destinations; compare with app navigation, destination wrappers, back handling and parental checks.
- Live TV and Sports settings content: source management, visibility, group ordering, channel editing, guide sources, matching, scoring, reminders, storage, sync and device-specific dialogs; compare against the complete StreamBridge settings hierarchy.
- Application and activity startup: source initialization, playback, background work and notifications; compare with Android/iOS application lifecycle and permissions.
- Home, search, player and profile integrations: channel cards, continue-watching, guide lookup, thumbnail settings and profile isolation require call-site review outside the module.
- Source layouts and launcher artwork are inventoried separately from behavior. Keep StreamBridge identity; reproduce applicable capabilities without transplanting identities or branding.
- Source tests are a separate inventory below. Test presence or a model-only port is not a passed platform or UI verification.

## Cross-module integration inventory

Each file below has a direct Live TV reference and must be checked for navigation, lifecycle, playback, profile, settings and shared UI wiring. Names identify source code locations, not a claim of ported behavior.

| Source integration file | Direct references | Target integration / status |
|---|---:|---|
| `MainActivity.kt` | 48 | platform application shell; review required |
| `ModernSidebarBlurPanel.kt` | 2 | platform application shell; review required |
| `<application entry>.kt` | 3 | platform application shell; review required |
| `core/diagnostics/DebugReport.kt` | 2 | shared core and platform adapters; review required |
| `core/player/StreamAutoPlaySelector.kt` | 5 | shared core and platform adapters; review required |
| `core/streams/PlaybackAvailability.kt` | 1 | shared core and platform adapters; review required |
| `core/sync/StartupSyncService.kt` | 1 | shared core and platform adapters; review required |
| `data/local/ContinueWatchingEnrichmentCache.kt` | 2 | shared data and persistence; review required |
| `launcher/AppIconManager.kt` | 6 | Android app/launcher integration; review applicability |
| `ui/components/CatalogRowSection.kt` | 1 | App navigation, destinations and related shared UI; review required |
| `ui/components/ContinueWatchingProgressLabel.kt` | 1 | App navigation, destinations and related shared UI; review required |
| `ui/components/ContinueWatchingSection.kt` | 2 | App navigation, destinations and related shared UI; review required |
| `ui/components/GridContinueWatchingSection.kt` | 1 | App navigation, destinations and related shared UI; review required |
| `ui/components/StartupSplashScreen.kt` | 3 | App navigation, destinations and related shared UI; review required |
| `ui/components/posteroptions/PosterOptionsDialog.kt` | 1 | App navigation, destinations and related shared UI; review required |
| `ui/navigation/<navigation host>.kt` | 62 | App navigation, destinations and related shared UI; review required |
| `ui/screens/detail/EpisodesSection.kt` | 1 | App navigation, destinations and related shared UI; review required |
| `ui/screens/detail/HeroSection.kt` | 2 | App navigation, destinations and related shared UI; review required |
| `ui/screens/home/ClassicHomeContent.kt` | 5 | App navigation, destinations and related shared UI; review required |
| `ui/screens/home/GridHomeContent.kt` | 4 | App navigation, destinations and related shared UI; review required |
| `ui/screens/home/HomeScreen.kt` | 1 | App navigation, destinations and related shared UI; review required |
| `ui/screens/home/HomeViewModel.kt` | 5 | App navigation, destinations and related shared UI; review required |
| `ui/screens/home/HomeViewModelContinueWatching.kt` | 4 | App navigation, destinations and related shared UI; review required |
| `ui/screens/home/HomeViewModelOnDemandContinueWatching.kt` | 3 | App navigation, destinations and related shared UI; review required |
| `ui/screens/home/ModernHomeRows.kt` | 1 | App navigation, destinations and related shared UI; review required |
| `ui/screens/home/ModernHomeRowsList.kt` | 5 | App navigation, destinations and related shared UI; review required |
| `ui/screens/player/PlayerMediaSourceFactory.kt` | 1 | App navigation, destinations and related shared UI; review required |
| `ui/screens/player/PlayerPlaybackNetworking.kt` | 2 | App navigation, destinations and related shared UI; review required |
| `ui/screens/player/PlayerRuntimeControllerInitialization.kt` | 1 | App navigation, destinations and related shared UI; review required |
| `ui/screens/player/PlayerRuntimeControllerObservers.kt` | 4 | App navigation, destinations and related shared UI; review required |
| `ui/screens/player/PlayerRuntimeControllerPlaybackEvents.kt` | 8 | App navigation, destinations and related shared UI; review required |
| `ui/screens/player/PlayerRuntimeControllerStreams.kt` | 3 | App navigation, destinations and related shared UI; review required |
| `ui/screens/player/PlayerSeekThumbs.kt` | 2 | App navigation, destinations and related shared UI; review required |
| `ui/screens/profile/ProfileSelectionViewModel.kt` | 1 | App navigation, destinations and related shared UI; review required |
| `ui/screens/search/SearchScreen.kt` | 10 | App navigation, destinations and related shared UI; review required |
| `ui/screens/settings/AppIconPicker.kt` | 3 | App navigation, destinations and related shared UI; review required |
| `ui/screens/settings/ChannelRowSettings.kt` | 4 | App navigation, destinations and related shared UI; review required |
| `ui/screens/settings/GroupTagsDialog.kt` | 1 | App navigation, destinations and related shared UI; review required |
| `ui/screens/settings/LiveTvSettingsContent.kt` | 119 | App navigation, destinations and related shared UI; review required |
| `ui/screens/settings/PlaybackSeekThumbnailSettings.kt` | 2 | App navigation, destinations and related shared UI; review required |
| `ui/screens/settings/SideMenuSettingsContent.kt` | 8 | App navigation, destinations and related shared UI; review required |
| `ui/screens/settings/SportsSettingsContent.kt` | 14 | App navigation, destinations and related shared UI; review required |
| `ui/screens/stream/StreamScreenViewModel.kt` | 1 | App navigation, destinations and related shared UI; review required |
| `youtube/YouTubeViewModel.kt` | 2 | media integration; review required |

The source application manifest, settings resources, player layouts and Live TV artwork/launcher resources also require platform-specific comparison. Copy behavior only; preserve StreamBridge identity.

## Source test inventory

| Source test | Target test candidates |
|---|---|
| `calendar/CalendarBuildWorkTest.kt` | No direct target test identified |
| `calendar/CalendarGuideWorkTest.kt` | No direct target test identified |
| `calendar/CalendarListsTest.kt` | calendar/LiveTvCalendarAirTimesTest.kt (name match only) |
| `data/BackgroundWorkPlaybackTest.kt` | LiveTvBackgroundWorkTest.kt (name match only) |
| `data/ChannelDisplayChangesTest.kt` | No direct target test identified |
| `data/EpgBrowsingPlaybackTest.kt` | No direct target test identified |
| `data/LiveTvHiddenViewTagsTest.kt` | No direct target test identified |
| `data/LiveTvImportProgressPreferencesTest.kt` | No direct target test identified |
| `data/M3uParserTest.kt` | m3u/M3uParserTest.kt (name match only) |
| `data/ProgrammeIdentityPoolTest.kt` | No direct target test identified |
| `data/RenamedChannelsTest.kt` | No direct target test identified |
| `data/XmltvParserEpisodeTest.kt` | No direct target test identified |
| `data/XmltvParserTimeTest.kt` | No direct target test identified |
| `home/HomeRowChannelsTest.kt` | No direct target test identified |
| `model/LiveTvGroupTagsTest.kt` | filter/LiveTvGroupTagsTest.kt (name match only) |
| `model/PlaylistAddressInputTest.kt` | No direct target test identified |
| `multiview/MultiviewChannelPolicyTest.kt` | No direct target test identified |
| `multiview/MultiviewPlaybackErrorsTest.kt` | No direct target test identified |
| `multiview/MultiviewSessionCoreTest.kt` | No direct target test identified |
| `multiview/MultiviewSourcePolicyTest.kt` | No direct target test identified |
| `multiview/MultiviewUiPolicyTest.kt` | No direct target test identified |
| `ondemand/VodHomeIdsTest.kt` | No direct target test identified |
| `player/LiveFrameRateTest.kt` | player/LiveFrameRateTest.kt (name match only) |
| `sports/ChannelPickerSearchTest.kt` | sports/LiveTvSportsPickerSearchTest.kt (name match only) |
| `sports/SportsAddonCatalogTest.kt` | sports/LiveTvSportsCatalogTest.kt (name match only) |
| `sports/SportsChannelRegionOrderTest.kt` | sports/LiveTvSportsChannelRegionTest.kt (name match only) |
| `sports/SportsDataFilesTest.kt` | No direct target test identified |
| `sports/SportsFeedCacheTest.kt` | sports/LiveTvSportsFeedCacheTest.kt (name match only) |
| `sports/SportsLaunchTest.kt` | sports/LiveTvSportsLaunchTest.kt (name match only) |
| `sports/SportsMatcherPlaybackTest.kt` | No direct target test identified |
| `sports/SportsPagePreparationTest.kt` | No direct target test identified |
| `sports/SportsParserReuseTest.kt` | No direct target test identified |
| `sports/SportsPlaybackPolicyTest.kt` | sports/LiveTvSportsPlaybackPolicyTest.kt (name match only) |
| `sports/SportsRowsTest.kt` | sports/LiveTvSportsRowsTest.kt (name match only) |
| `sports/SportsScoreDelayTest.kt` | sports/LiveTvSportsScoreDelayTest.kt (name match only) |
| `sports/SportsWatchLaunchTest.kt` | sports/LiveTvSportsLaunchTest.kt (name match only) |
| `sports/SportsWatchPolicyTest.kt` | sports/LiveTvSportsWatchPolicyTest.kt (name match only) |
| `sports/SportsWordBoundaryTest.kt` | No direct target test identified |
| `sports/TeamPickerSearchTest.kt` | sports/LiveTvSportsPickerSearchTest.kt (name match only) |
| `stalker/StalkerMediaHttpBoundaryTest.kt` | No direct target test identified |
| `stalker/StalkerMimeProbeTest.kt` | No direct target test identified |
| `stalker/StalkerMixedTransportTest.kt` | No direct target test identified |
| `stalker/StalkerPlaybackSafetyTest.kt` | No direct target test identified |
| `stalker/StalkerSourcePersistenceTest.kt` | No direct target test identified |
| `sync/SyncPartsTest.kt` | No direct target test identified |
| `ui/ChannelKeyLookupTest.kt` | No direct target test identified |
| `ui/ChannelSortingReuseTest.kt` | No direct target test identified |
| `ui/GuideProgramsTest.kt` | No direct target test identified |
| `ui/LiveTvChannelVisibilityTagsTest.kt` | filter/LiveTvChannelVisibilityTest.kt (name match only) |
| `ui/LiveTvFullscreenTest.kt` | No direct target test identified |
| `ui/ProgramDisplayTitleTest.kt` | No direct target test identified |

## Verification gates

- Inventory names and candidates must be reviewed against source behavior, not inferred from a matching file name.
- Exercise each screen, navigation route, state change, persistent reload and error/retry path on Android and iOS.
- Verify real playlist/EPG/add-on sources, playback, recording isolation, parental gates and concurrent streams; retain screenshots or reproducible evidence.
- Do not mark any item complete solely from a unit test. Latest Android, iOS and fixture runs must pass for the actual source revision.
