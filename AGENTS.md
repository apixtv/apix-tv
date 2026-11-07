# Architecture rules
- Keep movies inside the app feature package with declarative JSON extraction and bounded cancellable workers; downloaded executable plugin modules are retired to avoid cross-module build coupling.
- Movie account data and metadata cross the configured Worker gateway; favorites are scoped and authorized server-side, with account-partitioned local caches.
- Movie playback opens ComposeActivity immediately and feeds source updates through a lifecycle-cancellable session without recreating the player.
- Adapt imported playlists into the existing live channel models and navigation; encrypt persisted playlists with the existing Keystore mechanism, because imported URLs can contain credentials.
- Subtitle appearance belongs to device-local preferences and PlayerScreen; external subtitle headers and MIME types must survive the movie playback bridge.
- Movie favorites persist only canonical typed TMDB references, partitioned by the VIP account code hash, with acknowledged per-item sync and metadata hydrated via the existing gateway.
- Vidy extraction uses the provider browser session and explicit TMDB/AniList identifiers; never reinterpret a TMDB ID as AniList.
