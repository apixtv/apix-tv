package com.apix.pc.player.vlc

import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import uk.co.caprica.vlcj.factory.discovery.provider.DiscoveryDirectoryProvider
import java.io.File

/**
 * libVLC ships INSIDE the installer (`resources/windows/vlc`, downloaded by CI), so the
 * app never depends on the user having VLC installed. The bundled copy is searched first;
 * an installed VLC is only a fallback for local development.
 */
object VlcRuntime {
    @Volatile private var factory: MediaPlayerFactory? = null
    @Volatile var lastError: String? = null
        private set

    fun bundledDir(): File? {
        val roots = listOfNotNull(
            System.getProperty("compose.application.resources.dir"),
            File(System.getProperty("user.dir"), "resources/windows").path,
            File(System.getProperty("user.dir"), "app/resources/windows").path,
        )
        return roots.map { File(it, "vlc") }.firstOrNull { dir ->
            File(dir, "libvlc.dll").exists() || File(dir, "libvlc.so").exists() || File(dir, "libvlc.dylib").exists()
        }
    }

    fun factory(): MediaPlayerFactory? {
        factory?.let { return it }
        synchronized(this) {
            factory?.let { return it }
            val found = runCatching { NativeDiscovery().discover() }.getOrDefault(false)
            if (!found) {
                lastError = "تعذر تحميل محرك الفيديو (libVLC) المرفق بالتطبيق. أعد تثبيت البرنامج."
                return null
            }
            return runCatching {
                MediaPlayerFactory(
                    "--no-video-title-show",
                    "--no-snapshot-preview",
                    "--no-osd",
                    "--quiet",
                    "--intf=dummy",
                    "--network-caching=1500",
                    "--live-caching=1500",
                    "--http-reconnect",
                    "--adaptive-logic=highest",
                    "--no-sub-autodetect-file",
                    "--avcodec-hw=any",
                )
            }.onFailure { lastError = "تعذر تشغيل محرك الفيديو: ${it.message}" }
                .getOrNull()
                .also { factory = it }
        }
    }
}

/** Registered through META-INF/services so vlcj's discovery checks the bundled folder first. */
class BundledVlcDirectoryProvider : DiscoveryDirectoryProvider {
    override fun priority(): Int = 100
    override fun directories(): Array<String> = VlcRuntime.bundledDir()?.let { arrayOf(it.absolutePath) } ?: emptyArray()
    override fun supported(): Boolean = true
}
