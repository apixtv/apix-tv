# Architecture rules
- Movie Engine 3 contacts ordered Workers sequentially with at most one retry and preserves per-source metadata in the existing playback bridge; independent subtitles stay separate to prevent source switches from changing captions.
- Movie Engine 3 config is allowlisted identically in admin and movie-gateway, with parity tests; old and unknown movie settings survive admin saves for compatibility.
- Dashboard cache uses the device's local midnight boundary to refresh each civil day, including timezone and year transitions.
- Keep movies inside the app feature package with declarative JSON extraction and bounded cancellable workers; downloaded executable plugin modules are retired to avoid cross-module build coupling.
- Movie account data and metadata cross the configured Worker gateway; favorites are scoped and authorized server-side, with account-partitioned local caches.
- Movie playback opens ComposeActivity immediately and feeds source updates through a lifecycle-cancellable session without recreating the player.
- Adapt imported playlists into the existing live channel models and navigation; encrypt persisted playlists with the existing Keystore mechanism, because imported URLs can contain credentials.
- Subtitle appearance belongs to device-local preferences and PlayerScreen; external subtitle headers and MIME types must survive the movie playback bridge.
- Movie favorites persist only canonical typed TMDB references, partitioned by the VIP account code hash, with acknowledged per-item sync and metadata hydrated via the existing gateway.
- Vidy extraction uses the provider source API and tested enc=2 transform with TMDB movie/TV metadata; never reinterpret AniList identifiers as TMDB IDs.

- Playback initialization excludes discovered server/subtitle lists; metadata updates preserve the active source and subtitle, because discovery is not user selection.
- Server switches adopt that provider's quality variants; discoveries refresh the active provider rather than resetting its quality menu.
- Minimal favorite JSON is parsed into explicit Kotlin constructors and account-snapshot requests; Gson bypasses default fields and mutable credentials can cross accounts.

- Browse pages live in the movie ViewModel, keyed by category or studio and content kind; versioned requests isolate ordering and pagination and preserve lists on detail navigation.
- Series follows store typed TMDB IDs in account-partitioned preferences and use WorkManager with the existing metadata gateway; episode coordinates deduplicate alerts and the initial check establishes a baseline.
