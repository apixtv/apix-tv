package com.apix.pc.player.vlc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities

data class VlcTrack(val id: Int, val label: String)

/**
 * The desktop playback engine. libVLC decodes (hardware accelerated) and hands every
 * frame to us through a callback surface; frames are drawn by Compose, so the Android-style
 * controls, dialogs and subtitles are real Compose layers on top of the video instead of
 * fighting a heavyweight native window.
 */
class VlcEngine(private val audioOnly: Boolean = false) {
    /**
     * Current video frame as an immutable Skia image. Each frame is copied into its own image
     * on the VLC thread, so Compose never draws a bitmap that VLC is rewriting. (Drawing the
     * old shared, mutable bitmaps raced with the decoder and crashed the app with
     * "Failed to Image::makeFromBitmap".)
     */
    var frame by mutableStateOf<Image?>(null); private set
    var videoWidth by mutableStateOf(0); private set
    var videoHeight by mutableStateOf(0); private set
    var isPlaying by mutableStateOf(false); private set
    var isBuffering by mutableStateOf(true); private set
    var bufferPercent by mutableStateOf(0f); private set
    var positionMs by mutableStateOf(0L); private set
    var durationMs by mutableStateOf(0L); private set
    var isSeekable by mutableStateOf(false); private set
    var rate by mutableStateOf(1f); private set
    var hasError by mutableStateOf(false); private set
    var errorText by mutableStateOf<String?>(null); private set
    var ended by mutableStateOf(false); private set
    var audioTracks by mutableStateOf<List<VlcTrack>>(emptyList()); private set
    var videoTracks by mutableStateOf<List<VlcTrack>>(emptyList()); private set
    var spuTracks by mutableStateOf<List<VlcTrack>>(emptyList()); private set
    var selectedAudio by mutableStateOf(-1); private set
    var selectedVideo by mutableStateOf(-1); private set
    var selectedSpu by mutableStateOf(-1); private set
    var volume by mutableStateOf(100); private set

    /** Bumped on every new playback so UI timers/subtitles can reset. */
    var playbackGeneration by mutableStateOf(0); private set

    private val player: EmbeddedMediaPlayer? = VlcRuntime.factory()?.mediaPlayers()?.newEmbeddedMediaPlayer()
    val available: Boolean get() = player != null
    val unavailableReason: String? get() = if (player == null) VlcRuntime.lastError else null

    private var proxiedUrl: String? = null

    private class FrameFormat(val width: Int, val height: Int, val pixels: ByteArray) {
        val info: ImageInfo = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
    }
    @Volatile private var format: FrameFormat? = null
    /** Newest decoded frame waiting for the UI thread; older unshown frames are dropped. */
    private val pendingFrame = AtomicReference<Image?>(null)
    /** Frames recently replaced on screen; closed a few frames later, never while drawn. */
    private val retiredFrames = ArrayDeque<Image>()

    private fun publishFrame(img: Image) {
        val dropped = pendingFrame.getAndSet(img)
        if (dropped != null) { runCatching { dropped.close() }; return }
        SwingUtilities.invokeLater {
            val next = pendingFrame.getAndSet(null) ?: return@invokeLater
            frame?.let { retiredFrames.addLast(it) }
            frame = next
            while (retiredFrames.size > 3) runCatching { retiredFrames.removeFirst().close() }
        }
    }

    init {
        val p = player
        if (p != null && !audioOnly) {
            val factory = VlcRuntime.factory()!!
            val surface = factory.videoSurfaces().newVideoSurface(
                object : BufferFormatCallback {
                    override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
                        val w = sourceWidth.coerceAtLeast(1); val h = sourceHeight.coerceAtLeast(1)
                        format = FrameFormat(w, h, ByteArray(w * h * 4))
                        SwingUtilities.invokeLater { videoWidth = w; videoHeight = h }
                        return RV32BufferFormat(w, h)
                    }
                    override fun allocatedBuffers(buffers: Array<out ByteBuffer>) {}
                },
                object : RenderCallback {
                    override fun display(mediaPlayer: MediaPlayer, nativeBuffers: Array<out ByteBuffer>, bufferFormat: BufferFormat) {
                        try {
                            val f = format ?: return
                            if (bufferFormat.width != f.width || bufferFormat.height != f.height) return
                            val buf = nativeBuffers.firstOrNull() ?: return
                            buf.rewind()
                            if (buf.remaining() < f.pixels.size) return
                            buf.get(f.pixels, 0, f.pixels.size)
                            // makeRaster copies the pixels, so the next frame can reuse the array.
                            val img = Image.makeRaster(f.info, f.pixels, f.width * 4)
                            publishFrame(img)
                        } catch (_: Throwable) {
                            // A bad frame (resolution switch mid-stream) is skipped, never fatal.
                        }
                    }
                },
                true,
            )
            p.videoSurface().set(surface)
        }
        if (p != null) {
            p.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
                override fun opening(mediaPlayer: MediaPlayer) = ui { isBuffering = true; hasError = false; ended = false }
                override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) = ui {
                    bufferPercent = newCache
                    isBuffering = newCache < 100f
                }
                override fun playing(mediaPlayer: MediaPlayer) = ui { isPlaying = true; isBuffering = false; hasError = false; refreshTracks() }
                override fun paused(mediaPlayer: MediaPlayer) = ui { isPlaying = false }
                override fun stopped(mediaPlayer: MediaPlayer) = ui { isPlaying = false }
                override fun finished(mediaPlayer: MediaPlayer) = ui { isPlaying = false; ended = true }
                override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) = ui { positionMs = newTime; if (isBuffering && isPlaying) isBuffering = false }
                override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) = ui { durationMs = newLength }
                override fun seekableChanged(mediaPlayer: MediaPlayer, newSeekable: Int) = ui { isSeekable = newSeekable != 0 }
                override fun error(mediaPlayer: MediaPlayer) = ui {
                    hasError = true; isPlaying = false; isBuffering = false
                    errorText = "تعذر تشغيل البث من هذا الخادم."
                }
                override fun elementaryStreamAdded(mediaPlayer: MediaPlayer, type: uk.co.caprica.vlcj.media.TrackType, id: Int) = ui { refreshTracks() }
                override fun elementaryStreamSelected(mediaPlayer: MediaPlayer, type: uk.co.caprica.vlcj.media.TrackType, id: Int) = ui { refreshTracks() }
            })
        }
    }

    private inline fun ui(crossinline block: () -> Unit) = SwingUtilities.invokeLater { block() }

    private fun refreshTracks() {
        val p = player ?: return
        runCatching {
            audioTracks = p.audio().trackDescriptions().filter { it.id() >= 0 }.map { VlcTrack(it.id(), it.description() ?: "مسار ${it.id()}") }
            videoTracks = p.video().trackDescriptions().filter { it.id() >= 0 }.map { VlcTrack(it.id(), it.description() ?: "مسار ${it.id()}") }
            spuTracks = p.subpictures().trackDescriptions().filter { it.id() >= 0 }.map { VlcTrack(it.id(), it.description() ?: "ترجمة ${it.id()}") }
            selectedAudio = p.audio().track(); selectedVideo = p.video().track(); selectedSpu = p.subpictures().track()
        }
    }

    /**
     * Plays [url] with the stream's full header set. Plain UA/Referer go straight to VLC;
     * anything VLC can't send (Origin, Cookie, custom headers) or `.txt` HLS playlists go
     * through the loopback [HeaderProxy].
     */
    fun play(url: String, headers: Map<String, String>, startAtMs: Long = 0L) {
        val p = player ?: return
        HeaderProxy.close(proxiedUrl); proxiedUrl = null
        hasError = false; errorText = null; ended = false; isBuffering = true; positionMs = 0; durationMs = 0
        playbackGeneration++
        val extra = headers.keys.any { !it.equals("User-Agent", true) && !it.equals("Referer", true) }
        val path = url.substringBefore('?').lowercase()
        val needsProxy = url.startsWith("http", true) && (extra || path.endsWith(".txt") || path.endsWith(".css") || path.endsWith(".js") || path.endsWith(".png"))
        val mrl = if (needsProxy) HeaderProxy.open(url, headers).also { proxiedUrl = it } else url
        val opts = buildList {
            headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let { add(":http-user-agent=${it.value}") }
            headers.entries.firstOrNull { it.key.equals("Referer", true) }?.let { add(":http-referrer=${it.value}") }
            add(":network-caching=1500")
            if (audioOnly) add(":no-video")
            if (startAtMs > 0) add(":start-time=${startAtMs / 1000.0}")
        }
        p.media().play(mrl, *opts.toTypedArray())
        p.controls().setRate(rate)
    }

    fun togglePlay() { player?.controls()?.pause() }
    fun pause() { player?.controls()?.setPause(true) }
    fun resume() { player?.controls()?.setPause(false) }
    fun seekBy(ms: Long) { player?.controls()?.skipTime(ms) }
    fun seekTo(ms: Long) { player?.controls()?.setTime(ms.coerceAtLeast(0)) }
    fun setSpeed(r: Float) { rate = r; player?.controls()?.setRate(r) }
    fun selectAudio(id: Int) { player?.audio()?.setTrack(id); selectedAudio = id }
    fun selectVideo(id: Int) { player?.video()?.setTrack(id); selectedVideo = id }
    fun selectSpu(id: Int) { player?.subpictures()?.setTrack(id); selectedSpu = id }
    fun setSpuDelayMs(ms: Int) { player?.subpictures()?.setDelay(ms * 1000L) }
    fun changeVolume(v: Int) { volume = v.coerceIn(0, 200); player?.audio()?.setVolume(volume) }
    fun setMuted(m: Boolean) { player?.audio()?.isMute = m }

    fun stop() {
        runCatching { player?.controls()?.stop() }
        HeaderProxy.close(proxiedUrl); proxiedUrl = null
    }

    fun release() {
        stop()
        runCatching { player?.release() }
        pendingFrame.getAndSet(null)?.let { runCatching { it.close() } }
        SwingUtilities.invokeLater {
            val last = frame
            frame = null
            retiredFrames.forEach { runCatching { it.close() } }
            retiredFrames.clear()
            last?.let { runCatching { it.close() } }
        }
    }
}
