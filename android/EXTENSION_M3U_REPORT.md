# Extension loading and integrated M3U report

## Confirmed findings
- Sync previously saved a successful signature after caught download failures. One installed metadata record and one provider were sufficient to skip missing plugins.
- Plugin maps were populated before initialization; failures left partial registration behind. Cached-file counting ignored the loader's Boolean result.
- Provider searches had unbounded fan-out. Both variants use minification and the same ProGuard file; this alone does not explain the reported difference. Gradle explicitly warns that debuggable builds disable optimization and obfuscation despite minification being configured.
- Active ProGuard rules stripped errors/stack traces. Debug also permits user certificate authorities; Release uses system authorities. No evidence establishes a particular certificate or R8 failure for MonPlayerProvider.
- Gate import opened a separate M3U Activity, used duplicated blocking fetching, and retained lists only in memory without passing channel headers.

## Changed files
- `movies-engine/Plugs/PluginManager.kt`: sequential sync, isolated outcomes, verified cached files, transactional load registration/rollback, direct archive manifest reading and diagnostic failures.
- `movies-engine/Plugs/RepositoryManager.kt`: sequential index traversal with partial results, cancellation checks, HTTP/archive/hash/size validation, same-filesystem atomic downloads.
- `movies-engine/Plugs/ExtensionSyncReport.kt`: distinct download/load/repository/provider outcomes and redacted exception stack frames.
- `movies-engine/ui/data/ApixRepository.kt`: successful-cache writes only after complete sync, missing-item retries, bounded provider workers and cancellation propagation.
- `movies-engine/ui/data/ApixViewModel.kt`, `ApixModels.kt`: shared tracked sync operation, progress/outcomes and cancellation.
- `movies-engine/ui/ui/settings/SettingsScreen.kt`: real counts, in-app progress, cancellation and paged outcomes.
- `movies-engine/ui/ApixLauncherActivity.kt`: UI-thread guarded playback callbacks and request cancellation, user-triggered notification permission request.
- `app/proguard-rules.pro`: retain warning/error diagnostics; preserve only the new Gson playlist persistence models. Existing broad legacy keep rules were not expanded for plugin failures.
- `app/src/main/java/com/apix/app/iptv/M3uParser.kt`: metadata and supported per-channel headers, preserved raw stream URLs.
- `app/src/main/java/com/apix/app/iptv/M3uLiveSource.kt`: stable IDs and mapping into existing categories/channels/player headers.
- `app/src/main/java/com/apix/app/iptv/M3uPlaylistEngine.kt`: one cancellable fetching path, closed responses and encrypted persisted lists, refusing the legacy plaintext encryption fallback.
- `app/src/main/java/com/apix/app/viewmodel/MainViewModel.kt`: imported sources in live state, source selection, progress and persistence restore.
- `app/src/main/java/com/apix/app/ui/screens/MainScreen.kt`, `ComposeActivity.kt`: original page import dialog/source selection and unchanged channel/player navigation.
- `app/src/main/java/com/apix/app/GateActivity.java`, `app/src/main/AndroidManifest.xml`: route gate import into existing live screen, remove obsolete Activity registration.
- Deleted `app/src/main/java/com/apix/app/iptv/M3uChannelsActivity.kt`.
- `tests/EngineRulesCheck.kt`: executable Kotlin checks for metadata, URL tokens, headers, stable identity, invalid playlists and partial-sync accounting.

## Actual validation
- Kotlin rules compiled and ran successfully using the production parser, adapter, channel models and sync report. Only Android Log was stubbed for this JVM-only test.
- Manifest XML parsed successfully; no remaining M3uChannelsActivity or loadPlaylistBlocking references in Android Java/Kotlin source.
- Attempted `:app:assembleDebug :app:assembleRelease` with JDK 17. Gradle stopped during configuration with `SDK location not found`, before compiling application sources. Neither APK build is verified.
- No emulator/device was available. Real network import, encrypted Android Keystore readback, dynamic provider initialization, ANR/crash prevention and playback remain unverified.

## Required crash evidence
Reproduce the failed provider load/movie search on each failing variant and collect Android Logcat entries with tag `ApixExtensions` (the exception class and stack frames are retained without URL/secret messages). For Java/Kotlin crashes include `FATAL EXCEPTION`, the exception class, complete `Caused by` chain and stack frames. For native termination include `Fatal signal` and tombstone/backtrace. Share a redacted excerpt only; remove credentials, cookies, access tokens and credential-bearing URLs. No particular provider crash has been claimed fixed without this evidence.