package com.joojdevs.keys

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View

fun Context.dp(v: Float): Float = v * resources.displayMetrics.density
fun Context.dpi(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.sp(v: Float): Float = v * resources.displayMetrics.scaledDensity

private fun c(argb: Long): Int = argb.toInt()

/** Paleta do teclado. Visual inspirado no teclado da Samsung (teclas arredondadas, barra de sugestões limpa). */
class KbTheme(val dark: Boolean) {
    val bg = if (dark) c(0xFF000000) else c(0xFFE9EAEE)
    val key = if (dark) c(0xFF2C2C2E) else c(0xFFFFFFFF)
    val keyPressed = if (dark) c(0xFF4A4A4D) else c(0xFFD0D3DB)
    val fn = if (dark) c(0xFF1E1E20) else c(0xFFDADCE3)
    val fnPressed = if (dark) c(0xFF3A3A3D) else c(0xFFC4C7D0)
    val text = if (dark) c(0xFFF4F4F6) else c(0xFF1B1B1E)
    val hint = if (dark) c(0xFF9B9BA3) else c(0xFF8A8A93)
    val accent = if (dark) c(0xFF4C8DFF) else c(0xFF3E7BFA)
    val onAccent = c(0xFFFFFFFF)
    val balloon = if (dark) c(0xFF5E5E65) else c(0xFFFFFFFF)
    val balloonText = text
    val shadow = if (dark) c(0x00000000) else c(0x1F000000)
    val divider = if (dark) c(0x33FFFFFF) else c(0x22000000)
    val card = if (dark) c(0xFF1E1E20) else c(0xFFFFFFFF)
    val cardPressed = if (dark) c(0xFF3C3C41) else c(0xFFE4E6EC)

    companion object {
        fun resolve(ctx: Context, mode: Int): KbTheme {
            val night = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            return KbTheme(if (mode == 1) false else if (mode == 2) true else night)
        }
    }
}

fun roundBg(color: Int, radius: Float): GradientDrawable =
    GradientDrawable().apply { setColor(color); cornerRadius = radius }

fun pressableBg(normal: Int, pressed: Int, radius: Float): StateListDrawable =
    StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), roundBg(pressed, radius))
        addState(intArrayOf(), roundBg(normal, radius))
    }

fun View.setPressable(normal: Int, pressed: Int, radius: Float) { background = pressableBg(normal, pressed, radius) }

@Suppress("unused")
fun alpha(color: Int, a: Int): Int = Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
