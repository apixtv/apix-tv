package com.apix.app.ui.Home.Movies.engine

/** Detection-only DRM inspection. It never downloads, derives or prints decryption keys. */
internal object DrmProtectionInspector {
    fun inspect(manifestOrPage: String): String {
        val text = manifestOrPage.take(1_500_000)
        val schemes = linkedSetOf<String>()
        if (text.contains("urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed", true) ||
            text.contains("com.widevine.alpha", true)) schemes += "Widevine"
        if (text.contains("urn:uuid:9a04f079-9840-4286-ab92-e65be0885f95", true) ||
            text.contains("com.microsoft.playready", true)) schemes += "PlayReady"
        if (text.contains("e2719d58-a985-b3c9-781a-b030af78d30e", true) ||
            text.contains("clearkey", true)) schemes += "ClearKey signaling detected"
        if (text.contains("ContentProtection", true) || text.contains("Content_Protection", true)) {
            schemes += "DASH ContentProtection"
        }
        if (Regex("(?i)#EXT-X-KEY:[^\\n]*METHOD=(?!NONE)").containsMatchIn(text)) {
            schemes += "HLS encryption signaling detected"
        }
        return if (schemes.isEmpty()) "No recognized DRM/encryption signaling" else schemes.joinToString(", ")
    }
}
