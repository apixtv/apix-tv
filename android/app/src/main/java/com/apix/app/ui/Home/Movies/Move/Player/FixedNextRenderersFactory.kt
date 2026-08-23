package com.lagradost.cloudstream3.ui.player

import android.content.Context
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer

/**
 * Host-compatible renderer factory.
 *
 * The original Movies project used NextLib's FFmpeg renderer factory, but the
 * current APiX host uses Kotlin 1.9.22. The current NextLib artifact pulls a
 * Kotlin 2.x runtime, so referencing it directly makes the Movies module
 * incompatible with the host toolchain. This class preserves the player API
 * and the subtitle-renderer fix while relying only on stock Media3.
 */
@UnstableApi
class FixedNextRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    override fun buildTextRenderers(
        context: Context,
        output: TextOutput,
        outputLooper: Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>
    ) {
        out.add(TextRenderer(output, outputLooper))
    }
}
