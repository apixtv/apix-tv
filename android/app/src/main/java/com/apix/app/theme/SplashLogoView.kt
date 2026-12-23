package com.apix.app.theme

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import com.apix.app.R

/**
 * iPhone-style start-up mark: the APiX logo fades in from a soft blur-like scale, then a
 * slow light sweep glides across it while the app starts. No spinner, no text.
 */
class SplashLogoView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val logo: Bitmap = BitmapFactory.decodeResource(resources, R.drawable.splash_logo)
    private val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = PorterDuffColorFilter(Color.rgb(236, 236, 240), PorterDuff.Mode.SRC_IN)
    }
    /** Logo colour (themes set it through `ui.loader.logoTint`). */
    fun setTint(argb: Int) { logoPaint.colorFilter = PorterDuffColorFilter(argb, PorterDuff.Mode.SRC_IN); invalidate() }
    private val glintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) }
    private val dst = RectF()
    private var appear = 0f
    private var sweep = -0.4f
    private val easeOut = PathInterpolator(0.16f, 1f, 0.3f, 1f)

    private val appearAnim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 900; interpolator = LinearInterpolator()
        addUpdateListener { appear = it.animatedValue as Float; invalidate() }
    }
    private val sweepAnim = ValueAnimator.ofFloat(-0.4f, 1.4f).apply {
        duration = 2200; startDelay = 700; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.RESTART
        interpolator = PathInterpolator(0.45f, 0f, 0.25f, 1f)
        addUpdateListener { sweep = it.animatedValue as Float; invalidate() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val reduced = runCatching {
            android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
        if (reduced) { appear = 1f; invalidate(); return }
        appearAnim.start(); sweepAnim.start()
    }

    override fun onDetachedFromWindow() { appearAnim.cancel(); sweepAnim.cancel(); super.onDetachedFromWindow() }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (w * logo.height / logo.width.toFloat()).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val e = easeOut.getInterpolation(appear)
        val scale = 0.92f + 0.08f * e
        val w = width * scale; val h = height * scale
        dst.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
        logoPaint.alpha = (255 * e).toInt()
        val layer = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        canvas.drawBitmap(logo, null, dst, logoPaint)
        if (appear >= 1f) {
            val cx = width * sweep; val band = width * 0.22f
            glintPaint.shader = LinearGradient(cx - band, 0f, cx + band, height.toFloat(),
                intArrayOf(Color.TRANSPARENT, Color.argb(235, 255, 236, 190), Color.TRANSPARENT), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glintPaint)
        }
        canvas.restoreToCount(layer)
    }
}
