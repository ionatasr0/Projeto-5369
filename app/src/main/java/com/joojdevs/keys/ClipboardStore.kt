package com.joojdevs.keys

import android.content.ClipboardManager
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Histórico da área de transferência (arquivo privado do app). Itens fixados nunca saem sozinhos. */
class ClipboardStore(private val ctx: Context) {

    class Item(val text: String, var pinned: Boolean, val time: Long)

    val items = ArrayList<Item>()
    private val file get() = File(ctx.filesDir, "clipboard.json")
    private val maxUnpinned = 40

    init { load() }

    private fun load() {
        try {
            if (!file.exists()) return
            val arr = JSONArray(file.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                items.add(Item(o.getString("t"), o.optBoolean("p"), o.optLong("d")))
            }
        } catch (_: Exception) { }
    }

    fun save() {
        try {
            val arr = JSONArray()
            for (it in items) arr.put(JSONObject().put("t", it.text).put("p", it.pinned).put("d", it.time))
            file.writeText(arr.toString())
        } catch (_: Exception) { }
    }

    fun add(text: String) {
        val t = text.trim()
        if (t.isEmpty() || t.length > 5000) return
        val old = items.firstOrNull { it.text == t }
        if (old != null) {
            if (items.first() === old) return
            items.remove(old); items.add(0, old)   // sobe para o topo
        } else {
            items.add(0, Item(t, false, System.currentTimeMillis()))
            while (items.count { !it.pinned } > maxUnpinned) {
                val last = items.lastOrNull { !it.pinned } ?: break
                items.remove(last)
            }
        }
        save()
    }

    /** Lê o que está copiado agora (o teclado ativo tem permissão). Ignora itens marcados como sensíveis. */
    fun captureFrom(cm: ClipboardManager) {
        try {
            val clip = cm.primaryClip ?: return
            if (clip.itemCount == 0) return
            val extras = clip.description.extras
            if (extras != null && extras.getBoolean("android.content.extra.IS_SENSITIVE", false)) return
            val t = clip.getItemAt(0).coerceToText(ctx)?.toString() ?: return
            add(t)
        } catch (_: Exception) { }
    }

    fun togglePin(item: Item) { item.pinned = !item.pinned; save() }
    fun remove(item: Item) { items.remove(item); save() }
    fun clearUnpinned() { items.removeAll { !it.pinned }; save() }
    fun clearAll() { items.clear(); save() }

    /** Ordena: fixados primeiro, depois os mais novos (a lista já vem do mais novo para o mais antigo). */
    fun sorted(): List<Item> = items.filter { it.pinned } + items.filter { !it.pinned }
}
