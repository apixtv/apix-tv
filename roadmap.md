# APiX TV repairs

## Unified movie engine refactor
- [x] Relocate movie UI and remove legacy Gradle/plugin modules without dangling imports.
- [x] Implement bounded JSON rule extraction and retain VixSrc/TIMPD.
- [x] Route movie playback into ComposeActivity and preserve source/header updates.
- [x] Replace IPTV settings with VIP account information and logout.
- [x] Add four favorite shelves and secure VIP-scoped cloud synchronization/local cache.
- [x] Replace admin extension fields with validated provider JSON and source switches.
- [x] Validate available tests and Android build; document deployment/device blockers.

- [ ] Build Debug/Release APKs and verify real extraction/VIP favorites on a device — missing Android SDK/device and configured live test provider/account.

- [x] Remove forced maximum display refresh modes.
- [x] Preserve plugin/serialization contracts in minified builds.
- [x] Launch movie player immediately; resolve extensions and VixSrc concurrently.
- [x] Preserve signed HLS paths and resolve relative resources safely; handle 404.
- [x] Integrate error information into player control bar.
- [x] Monitor VPN changes using Android transport and server allowlist decisions; retain Debug diagnostics.
- [x] Use live startup ban decisions without persisted ban verdicts; bounded asynchronous startup.
- [x] Redesign numeric-code lockout with configured Telegram support and remote focus.
- [x] Run available tests and report Android validation limits.

## Extension loading and integrated M3U
- [x] Correct plugin load transactions, partial-sync retries, diagnostic outcomes and progress.
- [x] Bound and cancel movie provider searches; diagnose unconfirmed crashes without guessing.
- [x] Integrate encrypted, persisted M3U channels into the existing live page and player.
- [x] Run Kotlin rule tests and validate manifest/obsolete M3U references.
- [ ] Build both Android variants and test M3U playback on a device (legacy plugins retired) — blocked by missing Android SDK/device.
- [ ] Confirm the reported movie-search crash cause — blocked by missing device FATAL EXCEPTION/native crash log.
