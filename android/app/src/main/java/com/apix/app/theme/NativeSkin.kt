package com.apix.app.theme

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textfield.TextInputLayout

/**
 * Runtime 1.2: styles the classic (XML) start-up screens — link / name entry (Gate), code
 * activation, IPTV login, About — with the theme's `ui.screen` colours. Only colours, corners
 * and field styling change; layout, focus order and behaviour are the screens' own.
 */
object NativeSkin {
    @JvmStatic
    fun apply(activity: Activity) {
        runCatching { AndroidThemeEngine.current(activity) }
        val s = ApixSkin.screen ?: return
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val root = content.getChildAt(0) ?: return
        val d = activity.resources.displayMetrics.density
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(s.backgroundColor.toArgb(), s.backgroundColor.toArgb()))
        runCatching {
            activity.window.statusBarColor = s.statusBar.toArgb()
            activity.window.navigationBarColor = s.backgroundColor.toArgb()
        }
        walk(root, s, d)
    }

    private fun walk(v: View, s: ApixSkin.Screen, d: Float) {
        when (v) {
            is MaterialButton -> button(v, s, d)
            is TextInputLayout -> {
                v.boxBackgroundColor = s.fieldBackground.toArgb()
                v.boxStrokeColor = s.accent.toArgb()
                v.defaultHintTextColor = ColorStateList.valueOf(s.fieldHint.toArgb())
                v.hintTextColor = ColorStateList.valueOf(s.accent.toArgb())
                runCatching { v.setBoxCornerRadii(s.radius * d / 2, s.radius * d / 2, s.radius * d / 2, s.radius * d / 2) }
            }
            is EditText -> {
                v.setTextColor(s.fieldText.toArgb())
                v.setHintTextColor(s.fieldHint.toArgb())
                if (v.parent?.parent !is TextInputLayout) {
                    v.background = GradientDrawable().apply {
                        cornerRadius = s.buttonRadius * d
                        setColor(s.fieldBackground.toArgb())
                        setStroke((1 * d).toInt(), s.fieldBorder.toArgb())
                    }
                    val p = (14 * d).toInt(); v.setPadding(p, p * 3 / 4, p, p * 3 / 4)
                }
            }
            is TextView -> v.setTextColor(textColorFor(v.currentTextColor, s))
            is MaterialCardView -> { v.setCardBackgroundColor(s.surface.toArgb()); v.radius = s.radius * d; v.strokeColor = s.line.toArgb() }
            is ImageView -> Unit
        }
        if (v is ViewGroup && v !is MaterialButton) for (i in 0 until v.childCount) walk(v.getChildAt(i), s, d)
    }

    private fun button(b: MaterialButton, s: ApixSkin.Screen, d: Float) {
        val secondary = b.strokeWidth > 0 || (b.backgroundTintList?.defaultColor?.let { android.graphics.Color.alpha(it) < 60 } ?: false)
        val bg = if (secondary) s.secondaryButtonBackground else s.buttonBackground
        val fg = if (secondary) s.secondaryButtonText else s.buttonText
        b.backgroundTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
            intArrayOf(blend(bg.toArgb(), s.accent.toArgb()), bg.toArgb()),
        )
        b.setTextColor(fg.toArgb())
        b.iconTint = ColorStateList.valueOf(fg.toArgb())
        b.cornerRadius = (s.buttonRadius * d).toInt()
        b.strokeColor = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(s.accent.toArgb(), s.line.toArgb()))
        b.strokeWidth = (if (secondary) 1 * d else 0f).toInt().coerceAtLeast(if (secondary) 1 else 0)
    }

    /** Keeps the role of each label: bright → text, grey → secondary text, coloured → accent. */
    private fun textColorFor(current: Int, s: ApixSkin.Screen): Int {
        val r = android.graphics.Color.red(current); val g = android.graphics.Color.green(current); val b = android.graphics.Color.blue(current)
        val max = maxOf(r, g, b); val min = minOf(r, g, b)
        return when {
            max - min > 60 -> if (r > 180 && b < 120) s.accent.toArgb() else current
            max > 200 -> s.text.toArgb()
            else -> s.text2.toArgb()
        }
    }

    private fun blend(a: Int, b: Int): Int {
        fun m(x: Int, y: Int) = (x * 0.7f + y * 0.3f).toInt()
        return android.graphics.Color.argb(255, m(android.graphics.Color.red(a), android.graphics.Color.red(b)),
            m(android.graphics.Color.green(a), android.graphics.Color.green(b)), m(android.graphics.Color.blue(a), android.graphics.Color.blue(b)))
    }
}
