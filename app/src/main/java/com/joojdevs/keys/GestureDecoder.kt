package com.joojdevs.keys

import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Deslizar para digitar (swipe), 100% offline.
 *
 * Coordenadas chegam já normalizadas: 1 unidade = largura de uma tecla (x) / altura de uma linha (y).
 * Para cada palavra candidata (começa perto do início do traço e termina perto do fim):
 *  1. confere se o traço passa perto de todas as letras, na ordem certa (descarta rápido);
 *  2. compara a forma do traço com o "traço ideal" da palavra (centro das teclas ligadas por retas);
 *  3. soma frequência da palavra + o que o usuário costuma escrever depois da palavra anterior.
 */
object GestureDecoder {

    private const val N = 48          // pontos da comparação de forma
    private const val R = 120         // pontos da checagem de ordem
    private const val TOL = 0.95f     // quão longe da tecla o dedo pode passar
    private const val END_TOL = 1.1f

    class Cand(val word: String, val score: Float)

    fun decode(
        xs: FloatArray, ys: FloatArray,
        centers: Map<Char, FloatArray>,
        words: Array<String>, plain: Array<String>, bestByPlain: Map<String, Int>,
        extra: Map<String, Int>,          // palavras aprendidas (plain -> pseudo-rank)
        nextBoost: Map<String, Int>,      // palavras que costumam vir depois da anterior
        max: Int,
    ): List<String> {
        if (xs.size < 2) return emptyList()
        val g = resample(xs, ys, N) ?: return emptyList()
        val r = resample(xs, ys, R) ?: return emptyList()
        val pathLen = length(xs, ys)
        if (pathLen < 0.6f) return emptyList()

        val sx = g[0]; val sy = g[1]
        val ex = g[2 * N - 2]; val ey = g[2 * N - 1]
        val startOk = HashSet<Char>(); val endOk = HashSet<Char>()
        var bestS = ' '; var bestSd = Float.MAX_VALUE; var bestE = ' '; var bestEd = Float.MAX_VALUE
        for ((ch, c) in centers) {
            val ds = dist(sx, sy, c[0], c[1]); val de = dist(ex, ey, c[0], c[1])
            if (ds < END_TOL) startOk += ch
            if (de < END_TOL) endOk += ch
            if (ds < bestSd) { bestSd = ds; bestS = ch }
            if (de < bestEd) { bestEd = de; bestE = ch }
        }
        startOk += bestS; endOk += bestE

        val top = ArrayList<Cand>(max + 1)
        fun offer(word: String, p: String, rank: Int) {
            if (p.length < 2 || p[0] !in startOk || p[p.length - 1] !in endOk) return
            val seq = keySeq(p, centers) ?: return
            if (seq.size < 2) return
            val align = alignCost(r, seq) ?: return
            val shape = shapeCost(g, seq) ?: return
            var score = shape + 0.55f * align + 0.16f * log10(rank + 10f)
            val nb = nextBoost[p] ?: 0
            if (nb > 0) score -= 0.12f + 0.04f * minOf(nb, 5)
            // traços muito longos para palavras curtas (ou o contrário) perdem pontos
            var ideal = 0f
            for (i in 1 until seq.size) ideal += dist(seq[i - 1][0], seq[i - 1][1], seq[i][0], seq[i][1])
            score += 0.12f * kotlin.math.abs(pathLen - ideal) / (ideal + 1f)
            if (top.size < max || score < top.last().score) {
                if (top.any { it.word == word }) return
                top += Cand(word, score)
                top.sortBy { it.score }
                if (top.size > max) top.removeAt(top.size - 1)
            }
        }

        for (i in words.indices) {
            val p = plain[i]
            if (bestByPlain[p] != i) continue
            offer(words[i], p, i)
        }
        for ((w, rank) in extra) {
            val p = stripAccents(w)
            if (bestByPlain.containsKey(p)) continue
            offer(w, p, rank)
        }
        return top.map { it.word }
    }

    /** Centros das teclas da palavra, juntando letras repetidas ("carro" → c a r o). */
    private fun keySeq(p: String, centers: Map<Char, FloatArray>): List<FloatArray>? {
        val out = ArrayList<FloatArray>(p.length)
        var last = ' '
        for (ch in p) {
            if (ch == last) continue
            out += centers[ch] ?: return null
            last = ch
        }
        return out
    }

    /** Cada letra precisa ter um ponto do traço perto dela, em ordem. Retorna a distância média. */
    private fun alignCost(r: FloatArray, seq: List<FloatArray>): Float? {
        var idx = 0
        var sum = 0f
        val n = r.size / 2
        for ((k, c) in seq.withIndex()) {
            // a última letra é comparada com o fim do traço
            if (k == seq.size - 1) { sum += dist(r[2 * n - 2], r[2 * n - 1], c[0], c[1]); break }
            var j = idx
            while (j < n && dist(r[2 * j], r[2 * j + 1], c[0], c[1]) > TOL) j++
            if (j >= n) return null
            var best = dist(r[2 * j], r[2 * j + 1], c[0], c[1])
            while (j + 1 < n) {
                val d = dist(r[2 * j + 2], r[2 * j + 3], c[0], c[1])
                if (d <= best) { best = d; j++ } else break
            }
            sum += best
            idx = j
        }
        return sum / seq.size
    }

    private fun shapeCost(g: FloatArray, seq: List<FloatArray>): Float? {
        val xs = FloatArray(seq.size) { seq[it][0] }
        val ys = FloatArray(seq.size) { seq[it][1] }
        val t = resample(xs, ys, N) ?: return null
        var s = 0f
        for (i in 0 until N) s += dist(g[2 * i], g[2 * i + 1], t[2 * i], t[2 * i + 1])
        return s / N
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
