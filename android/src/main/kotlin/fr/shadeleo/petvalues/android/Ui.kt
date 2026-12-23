package fr.shadeleo.petvalues.android

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.widget.TextView

const val INK = 0xFF1D2433.toInt()
const val MUTED = 0xFF566074.toInt()
const val LINE = 0xFFD5DAE3.toInt()
const val SOFT = 0xFFEDF0F5.toInt()
const val GOOD = 0xFF137A48.toInt()
const val BAD = 0xFFB3261E.toInt()
const val WHITE = 0xFFFFFFFF.toInt()

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

fun Context.shape(color: Int, radiusDp: Int, strokeDp: Int = 0, strokeColor: Int = LINE) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radiusDp).toFloat()
    if (strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
}

fun Context.label(sizeSp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
    textSize = sizeSp
    setTextColor(color)
    if (bold) typeface = Typeface.DEFAULT_BOLD
}

fun Context.button(action: () -> Unit) = label(16f, INK, bold = true).apply {
    gravity = Gravity.CENTER
    minHeight = dp(48)
    setPadding(dp(12), 0, dp(12), 0)
    setOnClickListener { action() }
    accessibilityDelegate = object : android.view.View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: android.view.View, info: android.view.accessibility.AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = "android.widget.Button"
        }
    }
}

fun TextView.style(text: String, background: Int, color: Int) {
    this.text = text
    setTextColor(color)
    this.background = RippleDrawable(ColorStateList.valueOf(0x33888888), context.shape(background, 12), null)
}
