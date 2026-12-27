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

    @Suppress("DEPRECATION")
    private fun query(ctx: Context, limit: Int): List<Shot> {
        val out = ArrayList<Shot>()
        try {
            // Samsung guarda em DCIM/Screenshots, Motorola em Pictures/Screenshots
            val col = if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.RELATIVE_PATH else MediaStore.Images.Media.DATA
            val cols = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.MIME_TYPE)
            ctx.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cols, "$col LIKE ? OR $col LIKE ?", arrayOf("%Screenshot%", "%Captura%"),
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    val id = c.getLong(0)
                    out += Shot(id, ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id), c.getLong(1) * 1000, c.getString(2) ?: "image/png")
                }
            }
        } catch (_: Exception) { }
        return out
    }

    fun loadAsync(ctx: Context, limit: Int, done: (List<Shot>) -> Unit) {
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) requestPermissions(Screenshots.permissions(), 1)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        if (Screenshots.access(this) == Screenshots.Access.NONE && perms.isNotEmpty() && perms.none { shouldShowRequestPermissionRationale(it) }) {
            // negado de vez: só dá para liberar na tela do sistema
            Toast.makeText(this, "Libere em Permissões > Fotos e vídeos", Toast.LENGTH_LONG).show()
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) } catch (_: Exception) { }
        }
        finish()
    }
}
