# Unified movie engine

- Movie UI migrated from the removed movies-engine modules into the app feature. Live IPTV account classes retained under app/iptv.
- Declarative provider schema: id, name, url (supports {id}/{title}/{season}/{episode}), enabled, headers, steps. Step types: html, regex, rest/json, decode, unpack, cloudflare/webview, direct. Maximum 50 providers, three workers, twelve steps, bounded HTTP/page data and cancellable browser lifecycle.
- Direct extraction supports source/file tags, packed scripts, nested iframes, Fembed API source and Dood pass handshake patterns. No claim that every changing host works without real fixtures. Browser session cannot solve interactive CAPTCHA.
- Worker /functions/v1/movie-gateway reads movies_config, proxies metadata with server-only TIMPD key rotation, verifies existing authorized VIP devices and stores individual favorites. No direct client grants on favorites table.
- Original ComposeActivity/PlayerScreen receives immediate waiting screen and progressive server updates. Movie session cancellation stops the pending request. Protection in Debug/Release unchanged.
- Admin JSON/TXT parsing tests pass; JVM decoding/raw signed URL/P.A.C.K.E.R tests pass. Gradle configuration succeeded, but APK build stops at missing Android SDK. Android compilation, playback, notch and Release R8 are NOT verified.
- movie-gateway deployed; existing Worker proxy can forward its route without template changes. Requires a configured HTTPS WORKER_URL, active VIP code/device, TIMPD keys and actual provider JSON. End-to-end cloud favorite write/read and real extraction require those inputs/device.
