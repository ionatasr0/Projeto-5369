package com.joojdevs.keys

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.view.View
import java.io.File
import kotlin.math.max

fun Context.dp(v: Float): Float = v * resources.displayMetrics.density
fun Context.dpi(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.sp(v: Float): Float = v * resources.displayMetrics.scaledDensity

private fun c(argb: Long): Int = argb.toInt()

fun withAlpha(color: Int, a: Int): Int = (color and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

/** Mistura [a] com [b] (t = 0 → a, t = 1 → b), sem mexer na opacidade de [a]. */
fun mix(a: Int, b: Int, t: Float): Int = Color.argb(
    Color.alpha(a),
    (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
    (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
    (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
)

/** Um tema pronto. As outras cores (teclas apertadas, cartões, balão…) saem destas. */
class Preset(val id: Int, val name: String, val dark: Boolean, val bg: Int, val key: Int, val fn: Int, val text: Int, val accent: Int)

object Themes {
    const val SYSTEM = 0
    const val LIGHT = 1
    const val DARK = 2
    const val PHOTO = 3

    val light = Preset(LIGHT, "Claro", false, c(0xFFE4E6EB), c(0xFFFFFFFF), c(0xFFD2D5DD), c(0xFF1B1B1E), c(0xFF2F6BEB))
    val dark = Preset(DARK, "Escuro", true, c(0xFF000000), c(0xFF2C2C2E), c(0xFF1E1E20), c(0xFFF4F4F6), c(0xFF4C8DFF))
    val colors = listOf(
        Preset(10, "Grafite", true, c(0xFF1C1E22), c(0xFF34373D), c(0xFF282B30), c(0xFFF1F2F4), c(0xFF8AB4F8)),
        Preset(11, "Pajuçara", true, c(0xFF06242C), c(0xFF12414C), c(0xFF0B313A), c(0xFFE6F6F7), c(0xFF35C6C0)),
        Preset(12, "Mata", true, c(0xFF101F17), c(0xFF21392C), c(0xFF182C21), c(0xFFEAF5EC), c(0xFF6CCB82)),
        Preset(13, "Vinho", true, c(0xFF220E17), c(0xFF41202E), c(0xFF311722), c(0xFFFBEBF0), c(0xFFF0719A)),
        Preset(14, "Roxo", true, c(0xFF17122B), c(0xFF2E2650), c(0xFF221B3D), c(0xFFEFECFB), c(0xFFA58BFF)),
        Preset(15, "Areia", false, c(0xFFEBE3D5), c(0xFFFFFBF3), c(0xFFDCD1BD), c(0xFF352C1E), c(0xFFB3682A)),
        Preset(16, "Rosa", false, c(0xFFF3DCE4), c(0xFFFFF8FA), c(0xFFE7C5D1), c(0xFF3D1F2A), c(0xFFC93B73)),
        Preset(17, "Céu", false, c(0xFFD5E4F2), c(0xFFFAFDFF), c(0xFFBFD4E8), c(0xFF15283A), c(0xFF1C70B8)),
    )
    val accents = listOf(0, c(0xFF2F6BEB), c(0xFF0E9C93), c(0xFF2E9E4F), c(0xFFE08A00), c(0xFFE0483E), c(0xFFD63B7F), c(0xFF7C5CE0))

    fun preset(id: Int): Preset? = when (id) { LIGHT -> light; DARK -> dark; else -> colors.firstOrNull { it.id == id } }
    fun nameOf(id: Int) = when (id) { SYSTEM -> "Igual ao sistema"; PHOTO -> "Minha foto"; else -> preset(id)?.name ?: "Escuro" }
}

/** Cores prontas para desenhar o teclado. Com [photo], o fundo é a imagem e as teclas ficam translúcidas. */
class KbTheme(preset: Preset, accentOverride: Int = 0, val photo: Bitmap? = null, keysPct: Int = 100, dimPct: Int = 0, private val posPct: Int = 50) {
    constructor(dark: Boolean) : this(if (dark) Themes.dark else Themes.light)

    val dark = preset.dark
    private val ka = if (photo != null) (keysPct * 255 / 100) else 255
    private val fa = if (photo != null) (ka * 0.75f).toInt() else 255
    private val solidKey = preset.key
    val bg = preset.bg
    /** Fundo dos painéis por cima da foto: mais fechado, para o texto ficar legível */
    val panelBg = if (photo != null) withAlpha(bg, 0xB8) else bg
    val key = withAlpha(solidKey, ka)
    val keyPressed = withAlpha(mix(solidKey, preset.text, if (dark) 0.16f else 0.2f), max(ka, 200))
    val fn = withAlpha(preset.fn, fa)
    val fnPressed = withAlpha(mix(preset.fn, preset.text, 0.14f), max(fa, 200))
    val text = preset.text
    val hint = mix(preset.text, preset.bg, if (photo != null) 0.18f else 0.42f)
    val accent = if (accentOverride != 0) accentOverride else preset.accent
    val onAccent = if (Color.luminance(accent) > 0.45f) c(0xFF14161A) else c(0xFFFFFFFF)
    val balloon = if (dark) mix(solidKey, c(0xFFFFFFFF), 0.22f) else c(0xFFFFFFFF)
    val balloonText = if (dark) c(0xFFFFFFFF) else preset.text
    /** No claro o balão é branco sobre teclas brancas: precisa de contorno e sombra de verdade. */
    val balloonLine = if (dark) c(0x26FFFFFF) else withAlpha(mix(preset.bg, preset.text, 0.38f), 255)
    val balloonShadow = if (dark) c(0x66000000) else c(0x59000000)
    val shadow = if (dark || photo != null) c(0x00000000) else c(0x33000000)
    val divider = withAlpha(preset.text, 0x26)
    val card = withAlpha(if (dark) preset.fn else preset.key, if (photo != null) 0xD8 else 255)
    val cardPressed = mix(if (dark) preset.fn else preset.key, preset.text, 0.14f)
    private val scrim = withAlpha(if (dark) c(0xFF000000) else c(0xFFFFFFFF), dimPct * 255 / 100)

    fun backdrop(): Drawable = if (photo != null) PhotoDrawable(photo, posPct, scrim) else ColorDrawable(bg)

    companion object {
        fun isNight(ctx: Context) =
            (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

        fun isLandscape(ctx: Context) = ctx.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        fun resolve(ctx: Context, prefs: Prefs, id: Int = prefs.theme, land: Boolean = isLandscape(ctx)): KbTheme {
            val system = if (isNight(ctx)) Themes.dark else Themes.light
            if (id == Themes.PHOTO) {
                val bmp = ThemePhoto.load(ctx, prefs.photoTs)
                if (bmp != null) return KbTheme(
                    if (prefs.photoDark) Themes.dark else Themes.light, prefs.accent, bmp, prefs.photoKeys, prefs.photoDim,
                    if (land) prefs.photoPosLand else prefs.photoPos)
            }
            return KbTheme(Themes.preset(id) ?: system, prefs.accent)
        }
    }
}

/** A foto cortada para preencher o teclado, com um véu por cima para as letras aparecerem. */
class PhotoDrawable(private val bmp: Bitmap, private val posPct: Int, private val scrim: Int) : Drawable() {
    private val p = Paint(Paint.FILTER_BITMAP_FLAG)
    private val src = Rect()
    override fun draw(c: Canvas) {
        val w = bounds.width(); val h = bounds.height()
        if (w <= 0 || h <= 0) return
        val s = max(w / bmp.width.toFloat(), h / bmp.height.toFloat())
        val sw = (w / s).toInt().coerceIn(1, bmp.width); val sh = (h / s).toInt().coerceIn(1, bmp.height)
        val x = (bmp.width - sw) / 2; val y = (bmp.height - sh) * posPct / 100
        src.set(x, y, x + sw, y + sh)
        c.drawBitmap(bmp, src, bounds, p)
        if (Color.alpha(scrim) != 0) { c.save(); c.clipRect(bounds); c.drawColor(scrim); c.restore() }
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}

/** A foto do tema: copiada e reduzida para dentro do app (não depende mais da galeria). */
object ThemePhoto {
    private var cached: Bitmap? = null
    private var cachedTs = 0L
    private fun file(ctx: Context) = File(ctx.filesDir, "theme_photo.jpg")

    @Synchronized fun load(ctx: Context, ts: Long): Bitmap? {
        if (ts == 0L) return null
        if (ts == cachedTs && cached != null) return cached
        cached = try { BitmapFactory.decodeFile(file(ctx).path) } catch (_: Throwable) { null }
        cachedTs = ts
        return cached
    }

    @Synchronized fun delete(ctx: Context) { file(ctx).delete(); cached = null; cachedTs = 0L }

    /** Fora da thread principal. Retorna false se não deu para ler a imagem. */
    fun import(ctx: Context, uri: Uri): Boolean = try {
        val bmp = ImageDecoding.load(ctx, uri, 2200)      // deitado a foto estica até a largura toda: menor que isso, borra
        if (bmp == null) false else {
            val tmp = File(ctx.filesDir, "theme_photo.tmp")
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            tmp.renameTo(file(ctx))
        }
    } catch (_: Throwable) { false }
}

object ImageDecoding {
    /** Abre a imagem já reduzida (lado maior ≤ [maxSide]) e na rotação certa. */
    fun load(ctx: Context, uri: Uri, maxSide: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val big = max(info.size.width, info.size.height)
                if (big > maxSide) {
                    val k = maxSide / big.toFloat()
                    d.setTargetSize(max(1, (info.size.width * k).toInt()), max(1, (info.size.height * k).toInt()))
                }
            }
        }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var sample = 1
        while (max(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) } ?: return null
        val deg = try {
            ctx.contentResolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f }
            } ?: 0f
        } catch (_: Exception) { 0f }
        return if (deg == 0f) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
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
