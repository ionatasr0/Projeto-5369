package com.joojdevs.keys

import android.content.Context
import java.io.File
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Remove acentos: "você" → "voce". */
fun stripAccents(s: String): String {
    var plain = true
    for (ch in s) if (ch.code > 127) { plain = false; break }
    if (plain) return s
    val n = Normalizer.normalize(s, Normalizer.Form.NFD)
    val sb = StringBuilder(n.length)
    for (ch in n) if (Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) sb.append(ch)
    return sb.toString()
}

/**
 * Corretor e sugestões 100% offline.
 *  - dicionário por frequência (assets/words_pt.txt e words_en.txt)
 *  - palavras e pares de palavras aprendidos com o que o usuário digita (arquivos privados do app)
 */
class Predictor(private val ctx: Context) {

    private class Dict(val words: Array<String>, val plain: Array<String>) {
        val rank = HashMap<String, Int>(words.size * 2)
        val bestByPlain = HashMap<String, Int>(words.size * 2)
        /** índices ordenados pela forma sem acento (busca de prefixo por busca binária) */
        val sortedByPlain: IntArray
        /** índices agrupados por tamanho da forma sem acento */
        val byLen: Array<IntArray>

        init {
            for (i in words.indices) {
                rank.putIfAbsent(words[i], i)
                bestByPlain.putIfAbsent(plain[i], i)
            }
            sortedByPlain = (words.indices).sortedBy { plain[it] }.toIntArray()
            val maxLen = plain.maxOfOrNull { it.length } ?: 0
            val counts = IntArray(maxLen + 1)
            for (p in plain) counts[p.length]++
            val lists = Array(maxLen + 1) { IntArray(counts[it]) }
            val fill = IntArray(maxLen + 1)
            for (i in plain.indices) { val l = plain[i].length; lists[l][fill[l]++] = i }
            byLen = lists
        }
    }

    companion object { private const val COMMON_RANK = 25000 }

    @Volatile private var dict: Dict? = null
    @Volatile private var loadedLang: String = ""
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "joojkeys-predictor").apply { isDaemon = true } }

    // ---- aprendizado do usuário ----
    private val userWords = ConcurrentHashMap<String, Int>()
    private val bigrams = ConcurrentHashMap<String, ConcurrentHashMap<String, Int>>()
    private var dirty = false
    private val userFile get() = File(ctx.filesDir, "user_words.txt")
    private val bigramFile get() = File(ctx.filesDir, "user_bigrams.txt")

    init { io.execute { loadUser() } }

    fun setLanguage(lang: String) {
        if (lang == loadedLang) return
        loadedLang = lang
        io.execute {
            try {
                val list = ArrayList<String>(46000)
                ctx.assets.open("words_$lang.txt").bufferedReader().useLines { seq -> seq.forEach { if (it.isNotEmpty()) list.add(it) } }
                val words = list.toTypedArray()
                val plain = Array(words.size) { stripAccents(words[it]) }
                if (loadedLang == lang) dict = Dict(words, plain)
            } catch (e: Exception) { /* sem dicionário: teclado segue funcionando, só sem sugestões */ }
        }
    }

    val isReady get() = dict != null

    // ------------------------------------------------------------------ validade

    fun isValid(word: String): Boolean {
        val w = word.lowercase()
        if (w.length <= 1) return true
        if ((userWords[w] ?: 0) >= 2) return true
        val d = dict ?: return true   // enquanto carrega, não "corrige" nada
        // Palavras muito raras da lista costumam ser erros de digitação comuns ("teh", "definately")
        if ((d.rank[w] ?: Int.MAX_VALUE) >= COMMON_RANK) return false
        return !isMissingAccent(d, w)
    }

    /** "voce", "nao", "entao": existem no dicionário, mas a forma acentuada é muito mais comum. */
    private fun isMissingAccent(d: Dict, w: String): Boolean {
        if (stripAccents(w) != w) return false
        val best = d.bestByPlain[w] ?: return false
        val mine = d.rank[w] ?: return false
        return d.words[best] != w && best * 6 < mine
    }

    // ------------------------------------------------------------------ completar

    /** Palavras que começam com [prefix] (ignora acentos), as mais frequentes primeiro. */
    fun complete(prefix: String, max: Int): List<String> {
        val d = dict ?: return emptyList()
        val p = stripAccents(prefix.lowercase())
        if (p.isEmpty()) return emptyList()
        val order = d.sortedByPlain
        var lo = 0; var hi = order.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (d.plain[order[mid]] < p) lo = mid + 1 else hi = mid }
        val best = IntArray(max) { Int.MAX_VALUE }
        var i = lo
        while (i < order.size && d.plain[order[i]].startsWith(p)) {
            val idx = order[i]
            if (idx < best[max - 1]) {
                var j = max - 1
                while (j > 0 && best[j - 1] > idx) { best[j] = best[j - 1]; j-- }
                best[j] = idx
            }
            i++
        }
        val out = ArrayList<String>(max)
        val lower = prefix.lowercase()
        for (b in best) if (b != Int.MAX_VALUE && d.words[b] != lower) out.add(d.words[b])
        // palavras que o usuário aprendeu com esse prefixo
        if (out.size < max) {
            for ((w, n) in userWords) if (n >= 2 && w.startsWith(lower) && w != lower && w !in out) { out.add(w); if (out.size >= max) break }
        }
        return out
    }

    // ------------------------------------------------------------------ corrigir

    /**
     * Melhor correção para [word] (ou null se a palavra está certa / não há boa correção).
     * Só considera palavras comuns (rank < 25000) e distância pequena.
     */
    fun correction(word: String, strict: Boolean = false): String? = corrections(word, 1, strict).firstOrNull()

    /**
     * [strict] = palavra começa com maiúscula (pode ser nome próprio): só restaura acento
     * ou troca por uma palavra muito comum a uma letra de distância.
     */
    fun corrections(word: String, max: Int, strict: Boolean = false): List<String> {
        val d = dict ?: return emptyList()
        val lower = word.lowercase()
        if (lower.length < 2 || isValid(lower)) return emptyList()
        val s = stripAccents(lower)
        val result = ArrayList<String>(max)

        // 1) só faltou o acento ("voce" → "você")
        val exact = d.bestByPlain[s]
        if (exact != null && d.words[exact] != lower) result.add(d.words[exact])

        // 2) erro de digitação: Damerau-Levenshtein limitado
        val isRare = d.rank.containsKey(lower)            // existe, mas é rara: só troca por algo bem comum e muito parecido
        val maxDist = if (strict || isRare || s.length <= 4) 1 else 2
        val rankLimit = if (strict) 5000 else if (isRare) 8000 else COMMON_RANK
        data class Cand(val idx: Int, val score: Int)
        val cands = ArrayList<Cand>()
        for (len in maxOf(1, s.length - maxDist)..minOf(d.byLen.size - 1, s.length + maxDist)) {
            for (idx in d.byLen[len]) {
                if (idx >= rankLimit) continue
                val dist = boundedDistance(s, d.plain[idx], maxDist)
                if (dist < 0) continue
                if (dist == 0) continue
                val firstPenalty = if (d.plain[idx][0] != s[0]) 3 else 0
                cands.add(Cand(idx, dist * 10 + firstPenalty))
            }
        }
        cands.sortWith(compareBy<Cand>({ it.score }, { it.idx }))
        for (c in cands) {
            val w = d.words[c.idx]
            if (w !in result) result.add(w)
            if (result.size >= max) break
        }
        return result.take(max)
    }

    /** Distância (com troca de letras vizinhas) ou -1 se passar de [max]. */
    private fun boundedDistance(a: String, b: String, max: Int): Int {
        val la = a.length; val lb = b.length
        if (kotlin.math.abs(la - lb) > max) return -1
        var prev2 = IntArray(lb + 1)
        var prev = IntArray(lb + 1) { it }
        var cur = IntArray(lb + 1)
        var prevRowMin = 0
        for (i in 1..la) {
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..lb) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, prev2[j - 2] + 1)
                cur[j] = v
                if (v < rowMin) rowMin = v
            }
            if (minOf(rowMin, prevRowMin) > max) return -1
            prevRowMin = rowMin
            val t = prev2; prev2 = prev; prev = cur; cur = t
        }
        return if (prev[lb] <= max) prev[lb] else -1
    }

    // ------------------------------------------------------------------ próxima palavra

    fun nextWords(prev: String?, max: Int): List<String> {
        if (prev.isNullOrEmpty()) return emptyList()
        val m = bigrams[prev.lowercase()] ?: return emptyList()
        return m.entries.sortedByDescending { it.value }.take(max).map { it.key }
    }

    // ------------------------------------------------------------------ aprender

    /** Palavra concluída (espaço/pontuação). Conta pra aprender palavras novas e pares. */
    fun learn(word: String, prev: String?) {
        val w = word.lowercase()
        if (w.length < 2 || w.any { it.isDigit() }) return
        val known = dict?.rank?.containsKey(w) == true
        if (!known) bump(userWords, w, 1, 5000)
        if (!prev.isNullOrEmpty()) {
            val p = prev.lowercase()
            if (p.length >= 2 || p == "a" || p == "e" || p == "o") {
                val m = bigrams.getOrPut(p) { ConcurrentHashMap() }
                m[w] = (m[w] ?: 0) + 1
                if (bigrams.size > 6000) trimBigrams()
            }
        }
        dirty = true
    }

    /** O usuário quis exatamente essa palavra (desfez correção ou tocou na versão literal). */
    fun accept(word: String) {
        val w = word.lowercase()
        if (w.length < 2) return
        userWords[w] = maxOf(2, (userWords[w] ?: 0) + 1)
        dirty = true
    }

    private fun bump(m: MutableMap<String, Int>, k: String, by: Int, cap: Int) {
        m[k] = (m[k] ?: 0) + by
        if (m.size > cap) {
            val drop = m.entries.sortedBy { it.value }.take(cap / 10).map { it.key }
            drop.forEach { m.remove(it) }
        }
    }

    private fun trimBigrams() {
        val drop = bigrams.entries.sortedBy { e -> e.value.values.sum() }.take(600).map { it.key }
        drop.forEach { bigrams.remove(it) }
    }

    fun clearUser() {
        userWords.clear(); bigrams.clear(); dirty = false
        io.execute { userFile.delete(); bigramFile.delete() }
    }

    fun save() {
        if (!dirty) return
        dirty = false
        val w = HashMap<String, Int>(userWords)
        val b = HashMap<String, Map<String, Int>>().also { out -> bigrams.forEach { (k, v) -> out[k] = HashMap(v) } }
        io.execute {
            try {
                userFile.bufferedWriter().use { o -> w.forEach { (k, v) -> o.write("$k\t$v\n") } }
                bigramFile.bufferedWriter().use { o -> b.forEach { (k, m) -> m.forEach { (n, c) -> if (c >= 2) o.write("$k\t$n\t$c\n") } } }
            } catch (_: Exception) { }
        }
    }

    private fun loadUser() {
        try {
            if (userFile.exists()) userFile.forEachLine { line ->
                val p = line.split('\t'); if (p.size == 2) p[1].toIntOrNull()?.let { userWords[p[0]] = it }
            }
            if (bigramFile.exists()) bigramFile.forEachLine { line ->
                val p = line.split('\t'); if (p.size == 3) p[2].toIntOrNull()?.let { bigrams.getOrPut(p[0]) { ConcurrentHashMap() }[p[1]] = it }
            }
        } catch (_: Exception) { }
    }
}
