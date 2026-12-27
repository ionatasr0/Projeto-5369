package com.joojdevs.keys

import android.content.Context
import android.os.Handler
import android.os.Looper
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

    companion object {
        private const val COMMON_RANK = 25000
        /** Gírias e abreviações de chat, nomes do próprio usuário: nunca corrigir. */
        private val BUILTIN_OK = setOf(
            "agr", "qnd", "oq", "dps", "aq", "aki", "vdd", "ent", "vc", "vcs", "tb", "tbm", "pq", "blz", "mt", "mto", "td", "tdo", "hj", "msm", "cmg", "ctg", "pra", "pro", "né", "ne",
            "kk", "rs", "tmj", "fds", "pfv", "vlw", "flw", "obg", "sdds", "ngm", "mds", "sla", "eh", "ta", "tá", "to", "tô", "aff", "ok",
            "lol", "omg", "idk", "btw", "thx", "pls", "ty", "np", "imo", "brb", "gonna", "wanna", "gotta", "yeah", "yep", "nope",
            "ford", "jonatas", "jooj", "joojdevs", "joojkeys", "onda", "lume", "kotlin", "github", "whatsapp", "youtube", "spotify",
        )
        private fun isStretched(w: String): Boolean {
            var run = 1
            for (i in 1 until w.length) { if (w[i] == w[i - 1]) { run++; if (run >= 3) return true } else run = 1 }
            return false
        }
    }

    @Volatile private var dict: Dict? = null
    @Volatile private var gestures: Pair<Dict, GestureIndex>? = null
    /** Só para o deslizar: não espera corretor nem dicionário terminarem o que estão fazendo. */
    private val gestureExec = Executors.newSingleThreadExecutor { r ->
        Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY); r.run() }, "joojkeys-gesture").apply { isDaemon = true }
    }
    private val previewBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var cacheKey = ""
    @Volatile private var cacheVal: List<String> = emptyList()
    private val mainHandler = Handler(Looper.getMainLooper())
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
                if (loadedLang == lang) {
                    val d = Dict(words, plain)
                    dict = d
                    val gi = GestureIndex(words, plain, d.bestByPlain)
                    if (loadedLang == lang) { gestures = d to gi; warmUp(gi) }
                }
            } catch (e: Exception) { /* sem dicionário: teclado segue funcionando, só sem sugestões */ }
        }
    }

    val isReady get() = dict != null

    // ------------------------------------------------------------------ validade

    fun isValid(word: String): Boolean {
        val w = word.lowercase()
        if (w.length <= 1) return true
        if ((userWords[w] ?: 0) >= 2 || w in BUILTIN_OK) return true
        if (isStretched(w) || (w.length <= 4 && w.none { it in "aeiouáéíóúâêôãõ" })) return true   // "kkkk", "nossaaaa", "pq", "tmj"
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
     * Melhores correções para [word]. A distância considera o teclado: trocar por uma tecla vizinha
     * custa menos, e trocar duas letras de lugar também. Palavras mais frequentes ganham desempate.
     * [strict] = começa com maiúscula (pode ser nome próprio): só restaura acento ou troca por algo muito comum e parecido.
     */
    fun corrections(word: String, max: Int, strict: Boolean = false): List<String> {
        val key = "${word.lowercase()}|$strict|$max"
        if (key == cacheKey) return cacheVal
        val r = computeCorrections(word, max, strict)
        cacheVal = r; cacheKey = key
        return r
    }

    /** Resultado já calculado para essa palavra, ou null se ainda não foi. */
    fun cachedCorrection(word: String, strict: Boolean): String? =
        if ("${word.lowercase()}|$strict|1" == cacheKey) cacheVal.firstOrNull() else null

    fun hasCached(word: String, strict: Boolean) = "${word.lowercase()}|$strict|1" == cacheKey

    /** Calcula fora da thread principal (digitação nunca trava) e avisa no fim. */
    fun correctionAsync(word: String, strict: Boolean, done: () -> Unit) {
        io.execute {
            val r = computeCorrections(word, 1, strict)
            cacheVal = r; cacheKey = "${word.lowercase()}|$strict|1"
            mainHandler.post(done)
        }
    }

    private fun computeCorrections(word: String, max: Int, strict: Boolean): List<String> {
        val d = dict ?: return emptyList()
        val lower = word.lowercase()
        if (lower.length < 2 || isValid(lower)) return emptyList()
        val s = stripAccents(lower)
        val result = ArrayList<String>(max)

        // 1) só faltou o acento ("voce" -> "você")
        val exact = d.bestByPlain[s]
        if (exact != null && d.words[exact] != lower) result.add(d.words[exact])

        // 2) erro de digitação
        val isRare = d.rank.containsKey(lower)
        val maxCost = when {
            strict || isRare || s.length <= 3 -> 1.0f
            s.length <= 5 -> 1.7f
            else -> 2.2f
        }
        val rankLimit = if (strict) 5000 else if (isRare) 8000 else COMMON_RANK
        val span = maxCost.toInt()
        class Cand(val word: String, val score: Float)
        val cands = ArrayList<Cand>()
        fun consider(w: String, p: String, idx: Int) {
            val cost = weightedDistance(s, p, maxCost)
            if (cost <= 0f) return
            var score = cost + 0.3f * kotlin.math.log10((idx + 10).toFloat())
            if (p[0] != s[0] && !isAdjacent(p[0], s[0])) score += 0.5f
            cands.add(Cand(w, score))
        }
        for (len in maxOf(1, s.length - span)..minOf(d.byLen.size - 1, s.length + span)) {
            for (idx in d.byLen[len]) {
                if (idx >= rankLimit) continue
                consider(d.words[idx], d.plain[idx], idx)
            }
        }
        if (!strict) for ((w, n) in userWords) if (n >= 2 && kotlin.math.abs(w.length - s.length) <= span) consider(w, stripAccents(w), 20)
        cands.sortBy { it.score }
        for (c in cands) {
            if (c.word !in result) result.add(c.word)
            if (result.size >= max) break
        }
        return result.take(max)
    }

    // vizinhança das teclas no QWERTY
    private val keyPos: Map<Char, Pair<Float, Float>> = HashMap<Char, Pair<Float, Float>>().also { m ->
        listOf("qwertyuiop" to 0f, "asdfghjkl" to 0.25f, "zxcvbnm" to 0.75f).forEachIndexed { row, (letters, off) ->
            letters.forEachIndexed { i, ch -> m[ch] = (i + off) to row.toFloat() }
        }
    }

    private fun isAdjacent(a: Char, b: Char): Boolean {
        val pa = keyPos[a] ?: return false
        val pb = keyPos[b] ?: return false
        return a != b && kotlin.math.abs(pa.first - pb.first) <= 1.1f && kotlin.math.abs(pa.second - pb.second) <= 1f
    }

    /** Distância de edição com pesos (-1 se passar de [maxCost]): apagar/inserir = 1, tecla vizinha = 0,6, trocar ordem = 0,7. */
    private fun weightedDistance(a: String, b: String, maxCost: Float): Float {
        val la = a.length; val lb = b.length
        if (kotlin.math.abs(la - lb) > maxCost) return -1f
        var prev2 = FloatArray(lb + 1)
        var prev = FloatArray(lb + 1) { it.toFloat() }
        var cur = FloatArray(lb + 1)
        var prevRowMin = 0f
        for (i in 1..la) {
            cur[0] = i.toFloat()
            var rowMin = cur[0]
            for (j in 1..lb) {
                val sub = if (a[i - 1] == b[j - 1]) 0f else if (isAdjacent(a[i - 1], b[j - 1])) 0.6f else 1f
                var v = minOf(prev[j] + 1f, cur[j - 1] + 1f, prev[j - 1] + sub)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, prev2[j - 2] + 0.7f)
                cur[j] = v
                if (v < rowMin) rowMin = v
            }
            if (minOf(rowMin, prevRowMin) > maxCost) return -1f
            prevRowMin = rowMin
            val t = prev2; prev2 = prev; prev = cur; cur = t
        }
        val r = prev[lb]
        return if (r <= maxCost) r else -1f
    }

    // ------------------------------------------------------------------ próxima palavra

    /** Roda o decodificador algumas vezes no vazio: o Android otimiza o código antes do primeiro deslize de verdade. */
    private fun warmUp(gi: GestureIndex) {
        gestureExec.execute {
            try {
                val c = HashMap<Char, FloatArray>()
                keyPos.forEach { (ch, p) -> c[ch] = floatArrayOf(p.first + 0.5f, p.second + 0.5f) }
                for (w in listOf("casa", "voce", "porque", "minha", "entao", "teste")) for (n in 0..2)
                    GestureDecoder.decode(FloatArray(w.length) { c[w[it]]!![0] }, FloatArray(w.length) { c[w[it]]!![1] }, c, gi, emptyMap(), emptyMap(), 4)
            } catch (_: Exception) { }
        }
    }

    private fun decode(xs: FloatArray, ys: FloatArray, centers: Map<Char, FloatArray>, prev: String?): List<String> {
        val (d, gi) = gestures ?: return emptyList()
        return try {
            val extra = HashMap<String, Int>()
            userWords.forEach { (w, c) -> if (c >= 2 && !d.rank.containsKey(w)) extra[w] = 3000 }
            val nb = HashMap<String, Int>()
            prev?.let { pw -> bigrams[pw.lowercase()]?.forEach { (w, c) -> nb[stripAccents(w)] = c } }
            val r = GestureDecoder.decode(xs, ys, centers, gi, extra, nb, 4)
            val top = r.firstOrNull() ?: return r
            // mesmo traço, outro acento ("esta" / "está"): oferece como primeira alternativa
            val twin = twinOf(d, top) ?: return r
            (listOf(top, twin) + r.drop(1).filter { it != twin }).take(4)
        } catch (_: Exception) { emptyList() }
    }

    private fun twinOf(d: Dict, word: String): String? {
        val p = stripAccents(word)
        val order = d.sortedByPlain
        var lo = 0; var hi = order.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (d.plain[order[mid]] < p) lo = mid + 1 else hi = mid }
        var best = Int.MAX_VALUE
        while (lo < order.size && d.plain[order[lo]] == p) { if (d.words[order[lo]] != word && order[lo] < best) best = order[lo]; lo++ }
        return if (best < 8000) d.words[best] else null
    }

    /**
     * Decodifica o traço. Espera um instante pelo resultado para a palavra entrar antes de qualquer outra
     * tecla; se o aparelho estiver engasgado, entrega assim que ficar pronto em vez de travar o teclado.
     */
    fun decodeGesture(xs: FloatArray, ys: FloatArray, centers: Map<Char, FloatArray>, prev: String?, done: (List<String>) -> Unit) {
        val f = gestureExec.submit(java.util.concurrent.Callable { decode(xs, ys, centers, prev) })
        val now = try { f.get(120, java.util.concurrent.TimeUnit.MILLISECONDS) }
            catch (_: java.util.concurrent.TimeoutException) { null }
            catch (_: Exception) { emptyList() }
        if (now != null) { done(now); return }
        gestureExec.execute {
            val r = try { f.get() } catch (_: Exception) { emptyList() }
            mainHandler.post { done(r) }
        }
    }

    /** Palpite com o dedo ainda na tela. Se já tem um rodando, pula este. */
    fun previewGesture(xs: FloatArray, ys: FloatArray, centers: Map<Char, FloatArray>, prev: String?, done: (List<String>) -> Unit) {
        if (!previewBusy.compareAndSet(false, true)) return
        gestureExec.execute {
            val r = decode(xs, ys, centers, prev)
            previewBusy.set(false)
            mainHandler.post { done(r) }
        }
    }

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
