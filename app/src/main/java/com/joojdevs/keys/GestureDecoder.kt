package com.joojdevs.keys

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Dicionário preparado para o deslizar: palavras agrupadas por (primeira letra, última letra) e já
 * traduzidas para sequências de teclas. Assim cada traço só compara com as poucas palavras possíveis.
 */
class GestureIndex(val words: Array<String>, plain: Array<String>, bestByPlain: Map<String, Int>) {
    /** sequência de teclas (0..25) de cada palavra, sem repetidas seguidas; null = não dá pra deslizar */
    val seqs = arrayOfNulls<ByteArray>(words.size)
    private val buckets = Array(26 * 26) { IntArray(0) }

    init {
        val count = IntArray(26 * 26)
        for (i in words.indices) {
            if (bestByPlain[plain[i]] != i) continue
            val s = seqOf(plain[i]) ?: continue
            seqs[i] = s
            count[s[0] * 26 + s[s.size - 1]]++
        }
        for (b in buckets.indices) buckets[b] = IntArray(count[b])
        val fill = IntArray(26 * 26)
        for (i in words.indices) {
            val s = seqs[i] ?: continue
            val b = s[0] * 26 + s[s.size - 1]
            buckets[b][fill[b]++] = i      // continua em ordem de frequência
        }
    }

    fun bucket(first: Int, last: Int): IntArray = buckets[first * 26 + last]

    companion object {
        fun seqOf(p: String): ByteArray? {
            if (p.length < 2) return null
            val out = ByteArray(p.length)
            var n = 0
            for (ch in p) {
                if (ch !in 'a'..'z') return null
                val v = (ch - 'a').toByte()
                if (n == 0 || out[n - 1] != v) out[n++] = v
            }
            return if (n < 2) null else out.copyOf(n)
        }
    }
}

/**
 * Deslizar para digitar (swipe), 100% offline.
 *
 * Coordenadas chegam normalizadas: 1 unidade = largura de uma tecla (x) / altura de uma linha (y).
 *  1. só entram palavras que começam e terminam perto das pontas do traço e têm comprimento parecido;
 *  2. o traço é comparado com o caminho ideal da palavra permitindo "esticar" pedaços (DTW), porque
 *     ninguém desliza em velocidade constante nem faz cantos perfeitos;
 *  3. toda letra da palavra precisa ter o dedo passando por perto;
 *  4. frequência da palavra e o que costuma vir depois da anterior desempatam.
 */
object GestureDecoder {

    private const val N = 40              // pontos da comparação
    private const val BAND = 7            // quanto o traço pode adiantar/atrasar em relação ao ideal
    private const val END_TOL = 1.45f     // distância máxima das pontas até a tecla
    private const val INF = 1e9f
    private const val WIN = 8             // janela (em pontos) para achar cada letra do meio
    // pesos calibrados com traços simulados
    private const val W_SHAPE = 2.6f
    private const val W_MISS = 0.12f
    private const val W_ENDS = 0.29f
    private const val W_LEN = 0.08f
    private const val W_WARP = 0.2f
    private const val PRIOR = 0.12f

    fun decode(
        xs: FloatArray, ys: FloatArray,
        centers: Map<Char, FloatArray>,
        index: GestureIndex,
        extra: Map<String, Int>,          // palavras aprendidas (palavra -> pseudo-rank)
        nextBoost: Map<String, Int>,      // palavras (sem acento) que costumam vir depois da anterior
        max: Int,
    ): List<String> {
        if (xs.size < 2) return emptyList()
        val g = resample(xs, ys, N) ?: return emptyList()
        val pathLen = length(xs, ys)
        if (pathLen < 0.5f) return emptyList()

        val cx = FloatArray(26) { centers['a' + it]?.get(0) ?: -100f }
        val cy = FloatArray(26) { centers['a' + it]?.get(1) ?: -100f }
        val gx = FloatArray(N) { g[2 * it] }
        val gy = FloatArray(N) { g[2 * it + 1] }
        val sd = FloatArray(26) { dist(gx[0], gy[0], cx[it], cy[it]) }
        val ed = FloatArray(26) { dist(gx[N - 1], gy[N - 1], cx[it], cy[it]) }
        val sMin = sd.min(); val eMin = ed.min()

        // distância de cada tecla até cada ponto do traço (usada na checagem de ordem)
        val near = Array(26) { k -> FloatArray(N) { dist(gx[it], gy[it], cx[k], cy[k]) } }

        val ix = FloatArray(N); val iy = FloatArray(N)
        var prev = FloatArray(N + 1); var cur = FloatArray(N + 1)

        val bestW = arrayOfNulls<String>(max)
        val bestS = FloatArray(max) { INF }

        fun offer(word: String, seq: ByteArray, prior: Float) {
            val worst = bestS[max - 1]
            val n = seq.size
            val first = seq[0].toInt(); val last = seq[n - 1].toInt()
            val ends = W_ENDS * (sd[first] * sd[first] + ed[last] * ed[last])
            var score = prior + ends
            if (score >= worst) return

            var ideal = 0f
            for (i in 1 until n) ideal += dist(cx[seq[i - 1].toInt()], cy[seq[i - 1].toInt()], cx[seq[i].toInt()], cy[seq[i].toInt()])
            // cantos cortados encurtam o traço; tremidas alongam
            if (pathLen < ideal * 0.62f - 0.9f || pathLen > ideal * 1.45f + 1.8f) return
            score += W_LEN * abs(pathLen - ideal) / sqrt(ideal + 1f)
            if (score >= worst) return

            // toda letra do meio precisa de um ponto do traço por perto, mais ou menos onde ela deveria estar
            var miss = 0f
            var at = 0f
            for (k in 1 until n - 1) {
                val a = seq[k - 1].toInt(); val b = seq[k].toInt()
                at += dist(cx[a], cy[a], cx[b], cy[b])
                val o = (at / ideal * (N - 1)).toInt()
                val row = near[b]
                var bd = INF
                for (j in max(0, o - WIN)..min(N - 1, o + WIN)) if (row[j] < bd) bd = row[j]
                if (bd > 1.7f) return
                miss += bd * bd
            }
            if (n > 2) score += W_MISS * miss / (n - 2)
            if (score >= worst) return

            fillIdeal(seq, cx, cy, ideal, ix, iy)
            // DTW com faixa
            java.util.Arrays.fill(prev, INF); prev[0] = 0f
            val budget = (worst - score) * N / W_SHAPE
            for (i in 1..N) {
                java.util.Arrays.fill(cur, INF)
                val lo = max(1, i - BAND); val hi = min(N, i + BAND)
                var rowMin = INF
                val px = gx[i - 1]; val py = gy[i - 1]
                for (j in lo..hi) {
                    val dx = px - ix[j - 1]; val dy = py - iy[j - 1]
                    val d2 = dx * dx + dy * dy
                    val d = if (d2 < 1f) d2 else 2f * sqrt(d2) - 1f      // quadrático perto, linear longe
                    var m = prev[j - 1]
                    if (prev[j] + W_WARP < m) m = prev[j] + W_WARP
                    if (cur[j - 1] + W_WARP < m) m = cur[j - 1] + W_WARP
                    val v = m + d
                    cur[j] = v
                    if (v < rowMin) rowMin = v
                }
                if (rowMin > budget) return
                val t = prev; prev = cur; cur = t
            }
            score += W_SHAPE * prev[N] / N
            if (score >= worst) return

            for (i in 0 until max) if (bestW[i] == word) return
            var p = max - 1
            while (p > 0 && bestS[p - 1] > score) { bestS[p] = bestS[p - 1]; bestW[p] = bestW[p - 1]; p-- }
            bestS[p] = score; bestW[p] = word
        }

        fun prior(rank: Int, plainKey: String): Float {
            var v = PRIOR * ln(rank + 12f)
            val nb = if (nextBoost.isEmpty()) 0 else nextBoost[plainKey] ?: 0
            if (nb > 0) v -= 0.25f + 0.06f * min(nb, 6)
            return v
        }

        // pares de pontas mais prováveis primeiro: o corte por pontuação fica apertado logo cedo
        val starts = (0 until 26).filter { sd[it] < max(END_TOL, sMin + 0.15f) }.sortedBy { sd[it] }
        val ends = (0 until 26).filter { ed[it] < max(END_TOL, eMin + 0.15f) }.sortedBy { ed[it] }
        val hasBoost = nextBoost.isNotEmpty()
        for (s in starts) for (e in ends) for (i in index.bucket(s, e)) {
            val w = index.words[i]
            offer(w, index.seqs[i]!!, prior(i, if (hasBoost) stripAccents(w) else ""))
        }
        for ((w, rank) in extra) {
            val p = stripAccents(w)
            val seq = GestureIndex.seqOf(p) ?: continue
            if (sd[seq[0].toInt()] > END_TOL || ed[seq[seq.size - 1].toInt()] > END_TOL) continue
            offer(w, seq, prior(rank, p))
        }
        return bestW.filterNotNull()
    }


    /** Caminho ideal: retas entre os centros das teclas, em N pontos igualmente espaçados. */
    private fun fillIdeal(seq: ByteArray, cx: FloatArray, cy: FloatArray, total: Float, ix: FloatArray, iy: FloatArray) {
        val step = total / (N - 1)
        var k = 1
        var ax = cx[seq[0].toInt()]; var ay = cy[seq[0].toInt()]
        var bx = cx[seq[1].toInt()]; var by = cy[seq[1].toInt()]
        var segLen = dist(ax, ay, bx, by)
        var segStart = 0f
        for (o in 0 until N) {
            val at = o * step
            while (at > segStart + segLen && k < seq.size - 1) {
                segStart += segLen; k++
                ax = bx; ay = by; bx = cx[seq[k].toInt()]; by = cy[seq[k].toInt()]
                segLen = dist(ax, ay, bx, by)
            }
            val t = if (segLen <= 0f) 0f else min(1f, (at - segStart) / segLen)
            ix[o] = ax + (bx - ax) * t; iy[o] = ay + (by - ay) * t
        }
    }

    private fun length(xs: FloatArray, ys: FloatArray): Float {
        var l = 0f
        for (i in 1 until xs.size) l += dist(xs[i - 1], ys[i - 1], xs[i], ys[i])
        return l
    }

    /** n pontos igualmente espaçados ao longo do traço, intercalados (x0, y0, x1, y1…). */
    fun resample(xs: FloatArray, ys: FloatArray, n: Int): FloatArray? {
        val total = length(xs, ys)
        if (total <= 0f) return null
        val out = FloatArray(2 * n)
        val step = total / (n - 1)
        out[0] = xs[0]; out[1] = ys[0]
        var o = 1
        var acc = 0f
        var px = xs[0]; var py = ys[0]
        var i = 1
        while (i < xs.size && o < n) {
            val d = dist(px, py, xs[i], ys[i])
            if (acc + d >= step && d > 0f) {
                val t = (step - acc) / d
                val nx = px + t * (xs[i] - px); val ny = py + t * (ys[i] - py)
                out[2 * o] = nx; out[2 * o + 1] = ny; o++
                px = nx; py = ny; acc = 0f
            } else {
                acc += d; px = xs[i]; py = ys[i]; i++
            }
        }
        while (o < n) { out[2 * o] = xs[xs.size - 1]; out[2 * o + 1] = ys[ys.size - 1]; o++ }
        return out
    }

    private fun dist(ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = ax - bx; val dy = ay - by
        return sqrt(dx * dx + dy * dy)
    }
}
