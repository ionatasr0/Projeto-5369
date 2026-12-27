package com.joojdevs.keys

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import android.widget.Toast
import java.util.concurrent.Executors

/** Capturas de tela recentes, lidas direto da galeria (nada é copiado até você tocar numa delas). */
object Screenshots {
    class Shot(val id: Long, val uri: Uri, val time: Long, val mime: String)

    enum class Access { NONE, PARTIAL, FULL }

    private fun granted(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun access(ctx: Context): Access = when {
        Build.VERSION.SDK_INT < 33 -> if (granted(ctx, Manifest.permission.READ_EXTERNAL_STORAGE)) Access.FULL else Access.NONE
        granted(ctx, Manifest.permission.READ_MEDIA_IMAGES) -> Access.FULL
        Build.VERSION.SDK_INT >= 34 && granted(ctx, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> Access.PARTIAL
        else -> Access.NONE
    }

    fun permissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /** [recent]: últimas imagens da galeria, para quando nenhuma parece captura. [seen]: quantas o Android deixou ver. */
    class Result(
        val shots: List<Shot> = emptyList(), val recent: List<Shot> = emptyList(),
        val seen: Int = 0, val error: String? = null, val loading: Boolean = true,
    )

    private val words = listOf("screenshot", "screen_shot", "screen-shot", "screen shot", "captura", "screencap")

    /**
     * Olha as imagens mais novas e separa as capturas. Cada marca (e cada idioma) usa pasta e nome diferentes,
     * então confere pasta, álbum e nome; se nada bater, vale a imagem que tem o tamanho exato da tela.
     */
    @Suppress("DEPRECATION")
    private fun query(ctx: Context, limit: Int): Result {
        val named = ArrayList<Shot>(); val sized = ArrayList<Shot>(); val recent = ArrayList<Shot>()
        var seen = 0
        val size = android.graphics.Point()
        try { (ctx.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager).getDisplay(android.view.Display.DEFAULT_DISPLAY)?.getRealSize(size) } catch (_: Exception) { }
        val short = minOf(size.x, size.y); val long = maxOf(size.x, size.y)
        try {
            val m = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val cols = arrayOf(
                MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.MIME_TYPE,
                if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.RELATIVE_PATH else MediaStore.Images.Media.DATA,
                MediaStore.Images.Media.BUCKET_DISPLAY_NAME, MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.WIDTH, MediaStore.Images.Media.HEIGHT,
            )
            val c = ctx.contentResolver.query(m, cols, null, null, "${MediaStore.Images.Media.DATE_ADDED} DESC")
                ?: return Result(error = "sem resposta", loading = false)
            c.use {
                while (c.moveToNext() && seen < 1500 && named.size < limit) {
                    seen++
                    val id = c.getLong(0)
                    val s = Shot(id, ContentUris.withAppendedId(m, id), c.getLong(1) * 1000, c.getString(2) ?: "image/png")
                    if (recent.size < limit) recent += s
                    val where = "${c.getString(3)}|${c.getString(4)}|${c.getString(5)}".lowercase()
                    val w = c.getInt(6); val h = c.getInt(7)
                    if (words.any { it in where }) named += s
                    else if (long > 0 && minOf(w, h) == short && maxOf(w, h) == long && sized.size < limit) sized += s
                }
            }
        } catch (e: Exception) { return Result(seen = seen, error = e.javaClass.simpleName, loading = false) }
        return Result(named.ifEmpty { sized }, recent, seen, null, false)
    }

    fun loadAsync(ctx: Context, limit: Int, done: (Result) -> Unit) {
        val app = ctx.applicationContext
        Thumbs.exec.execute { val r = query(app, limit); Thumbs.main.post { done(r) } }
    }
}

/** Miniaturas carregadas fora da thread principal, com cache pequeno. */
object Thumbs {
    val exec = Executors.newFixedThreadPool(2) { r -> Thread(r, "joojkeys-thumbs").apply { isDaemon = true } }
    val main = Handler(Looper.getMainLooper())
    private val cache = object : LruCache<String, Bitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    fun into(v: ImageView, uri: Uri, px: Int) {
        val key = uri.toString()
        v.tag = key
        cache.get(key)?.let { v.setImageBitmap(it); return }
        val app = v.context.applicationContext
        exec.execute {
            val b = try {
                if (Build.VERSION.SDK_INT >= 29 && uri.authority == MediaStore.AUTHORITY) app.contentResolver.loadThumbnail(uri, Size(px, px), null)
                else ImageDecoding.load(app, uri, px)
            } catch (_: Throwable) { null } ?: return@execute
            cache.put(key, b)
            main.post { if (v.tag == key) v.setImageBitmap(b) }
        }
    }
}

/** Um teclado não pode pedir permissão sozinho: esta tela invisível pede e some. */
class PhotoPermissionActivity : Activity() {
    private var before = Screenshots.Access.NONE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        before = Screenshots.access(this)
        if (savedInstanceState == null) requestPermissions(Screenshots.permissions(), 1)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        val now = Screenshots.access(this)
        val blocked = now == Screenshots.Access.NONE && perms.isNotEmpty() && perms.none { shouldShowRequestPermissionRationale(it) }
        if (blocked || (now == Screenshots.Access.PARTIAL && before == Screenshots.Access.PARTIAL)) {
            // negado de vez, ou continuou só com algumas: o caminho certo é a tela do sistema
            Toast.makeText(this, "Em Permissões > Fotos e vídeos, marque Sempre permitir todas", Toast.LENGTH_LONG).show()
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) } catch (_: Exception) { }
        }
        finish()
    }
}
