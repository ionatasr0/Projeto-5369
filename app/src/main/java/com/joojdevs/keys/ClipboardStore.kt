package com.joojdevs.keys

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Patterns
import android.webkit.MimeTypeMap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** Histórico da área de transferência (arquivos privados do app). Itens fixados nunca saem sozinhos. */
class ClipboardStore(private val ctx: Context) {

    /** Texto, ou imagem quando [image] tem o nome do arquivo guardado em [dir]. */
    class Item(val text: String, var pinned: Boolean, var time: Long, val image: String? = null, val mime: String = "image/png") {
        val isImage get() = image != null
        val isLink by lazy { image == null && text.length < 2000 && !text.contains(' ') && !text.contains('\n') && Patterns.WEB_URL.matcher(text).matches() }
    }

    val items = ArrayList<Item>()
    val dir = File(ctx.filesDir, "clips")
    /** Avisa o painel aberto quando algo novo entra. */
    var onChange: (() -> Unit)? = null

    private val file get() = File(ctx.filesDir, "clipboard.json")
    private val state = ctx.getSharedPreferences("clip_state", Context.MODE_PRIVATE)
    private val maxTexts = 60
    private val maxImages = 20
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "joojkeys-clips").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    init { load() }

    fun fileOf(item: Item) = File(dir, item.image ?: "")

    private fun load() {
        try {
            if (!file.exists()) return
            val arr = JSONArray(file.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val img = o.optString("i").ifEmpty { null }
                if (img != null && !File(dir, img).exists()) continue
                items.add(Item(o.optString("t"), o.optBoolean("p"), o.optLong("d"), img, o.optString("m", "image/png")))
            }
        } catch (_: Exception) { }
    }

    private fun save() {
        val arr = JSONArray()
        for (it in items) {
            val o = JSONObject().put("t", it.text).put("p", it.pinned).put("d", it.time)
            if (it.image != null) o.put("i", it.image).put("m", it.mime)
            arr.put(o)
        }
        val s = arr.toString()
        io.execute { try { file.writeText(s) } catch (_: Exception) { } }
    }

    private fun add(text: String) {
        val t = text.trim()
        if (t.isEmpty() || t.length > 5000) return
        val old = items.firstOrNull { !it.isImage && it.text == t }
        if (old != null) {
            items.remove(old); old.time = System.currentTimeMillis(); items.add(0, old)   // sobe para o topo
        } else items.add(0, Item(t, false, System.currentTimeMillis()))
        trim()
    }

    private fun trim() {
        for ((img, cap) in listOf(false to maxTexts, true to maxImages)) {
            val loose = items.filter { !it.pinned && it.isImage == img }
            for (x in loose.drop(cap)) drop(x)
        }
        save()
        onChange?.invoke()
    }

    private fun drop(item: Item) {
        items.remove(item)
        if (item.isImage) { val f = fileOf(item); io.execute { f.delete() } }
    }

    /** Lê o que está copiado agora (o teclado ativo tem permissão). Ignora itens marcados como sensíveis. */
    fun captureFrom(cm: ClipboardManager) {
        try {
            val desc = cm.primaryClipDescription ?: return
            // a mesma cópia só entra uma vez: o que você apagou daqui não volta ao reabrir o teclado
            val stamp = desc.timestamp
            if (stamp != 0L && stamp == state.getLong("last", -1L)) return
            val clip = cm.primaryClip ?: return
            if (clip.itemCount == 0) return
            state.edit().putLong("last", stamp).apply()
            if (desc.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true) return
            val it = clip.getItemAt(0)
            val uri = it.uri
            if (uri != null && desc.hasMimeType("image/*")) {
                if (uri.authority != "${ctx.packageName}.files") addImage(uri)
                return
            }
            if (it.text == null && it.htmlText == null && uri != null) return      // arquivo qualquer: não vira "content://…"
            add(it.coerceToText(ctx)?.toString() ?: return)
        } catch (_: Exception) { }
    }

    private fun addImage(uri: Uri) {
        io.execute {
            try {
                val mime = ctx.contentResolver.getType(uri) ?: "image/png"
                val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "png"
                val now = System.currentTimeMillis()
                dir.mkdirs()
                val f = File(dir, "$now.$ext")
                if (!copyLimited(uri, f)) { f.delete(); return@execute }
                main.post { items.add(0, Item("", false, now, f.name, mime)); trim() }
            } catch (_: Exception) { }
        }
    }

    /** Copia até 20 MB (imagem maior que isso não vale o espaço). */
    private fun copyLimited(uri: Uri, out: File): Boolean {
        val input = ctx.contentResolver.openInputStream(uri) ?: return false
        input.use { i -> out.outputStream().use { o ->
            val buf = ByteArray(64 * 1024); var total = 0L
            while (true) { val n = i.read(buf); if (n < 0) break; total += n; if (total > 20_000_000) return false; o.write(buf, 0, n) }
            return total > 0
        } }
    }

    fun togglePin(item: Item) { item.pinned = !item.pinned; save() }
    fun remove(item: Item) { drop(item); save() }
    fun clearUnpinned() { items.filter { !it.pinned }.forEach { drop(it) }; save() }
    fun clearAll() { items.toList().forEach { drop(it) }; save() }
}
