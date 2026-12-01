package com.apix.app.ui.Home.Movies.data.anime

/**
 * A source WebView is a hidden extractor only. Mute its HTML media without
 * changing the device's global audio volume.
 */
internal object AnimeWebViewScripts {
    val MUTE_MEDIA = """
        (function() {
            if (window.__apixMutedWebViewMedia) return;
            window.__apixMutedWebViewMedia = true;

            function mute(element) {
                try {
                    element.muted = true;
                    element.defaultMuted = true;
                    element.volume = 0;
                } catch (e) {}
            }

            var mediaPrototype = window.HTMLMediaElement && HTMLMediaElement.prototype;
            if (mediaPrototype && !mediaPrototype.__apixMutePatched) {
                var originalPlay = mediaPrototype.play;
                mediaPrototype.play = function() {
                    mute(this);
                    return originalPlay.apply(this, arguments);
                };

                var mutedDescriptor = Object.getOwnPropertyDescriptor(mediaPrototype, "muted");
                if (mutedDescriptor && mutedDescriptor.set && mutedDescriptor.get) {
                    Object.defineProperty(mediaPrototype, "muted", {
                        configurable: true,
                        enumerable: mutedDescriptor.enumerable,
                        get: function() { return mutedDescriptor.get.call(this); },
                        set: function() { mutedDescriptor.set.call(this, true); }
                    });
                }
                mediaPrototype.__apixMutePatched = true;
            }

            function muteAll() {
                if (document.querySelectorAll) {
                    document.querySelectorAll("audio, video").forEach(mute);
                }
            }

            document.addEventListener("play", function(event) { mute(event.target); }, true);
            document.addEventListener("loadedmetadata", function(event) { mute(event.target); }, true);
            if (document.documentElement && window.MutationObserver) {
                new MutationObserver(muteAll).observe(document.documentElement, {
                    childList: true, subtree: true
                });
            }
            muteAll();
        })();
    """.trimIndent()
}
