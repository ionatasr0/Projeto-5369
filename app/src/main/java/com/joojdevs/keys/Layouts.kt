package com.joojdevs.keys

object K {
    const val SHIFT = -1
    const val DELETE = -2
    const val ENTER = -3
    const val SYM = -4      // ?123
    const val ABC = -5      // volta para letras
    const val GLOBE = -6
    const val SYM2 = -7     // =\<
    const val SPACER = -99
    const val SPACE = 32
}

enum class Layer { LETTERS, SYMBOLS, SYMBOLS2 }

/**
 * Uma tecla. [code] == 0 → tecla de caractere (insere [label]); códigos negativos são teclas especiais.
 * [alts] aparecem no popup ao segurar a tecla.
 */
class Key(
    val label: String,
    val code: Int = 0,
    val w: Float = 1f,
    val alts: List<String> = emptyList(),
    val hint: String? = null,
) {
    val isChar get() = code == 0
    val isSpacer get() = code == K.SPACER
    val isFn get() = code < 0 && code != K.SPACER
}

object Layouts {
    private val ptAlts = mapOf(
        "a" to listOf("á", "à", "ã", "â", "ä"),
        "e" to listOf("é", "ê", "è", "ë"),
        "i" to listOf("í", "î", "ì", "ï"),
        "o" to listOf("ó", "ô", "õ", "ò", "ö"),
        "u" to listOf("ú", "ü", "ù", "û"),
        "c" to listOf("ç"),
        "n" to listOf("ñ"),
    )
    private val enAlts = mapOf(
        "a" to listOf("à", "á", "â", "ä", "æ", "ã", "å"),
        "e" to listOf("é", "è", "ê", "ë"),
        "i" to listOf("í", "ì", "î", "ï"),
        "o" to listOf("ó", "ò", "ô", "ö", "õ", "ø"),
        "u" to listOf("ú", "ù", "û", "ü"),
        "c" to listOf("ç"),
        "n" to listOf("ñ"),
        "s" to listOf("ß"),
    )
    private val symAlts = mapOf(
        "$" to listOf("R$", "€", "£", "¥", "¢"),
        "-" to listOf("–", "—", "•"),
        "'" to listOf("‘", "’"),
        "\"" to listOf("“", "”", "«", "»"),
        "?" to listOf("¿"),
        "!" to listOf("¡"),
        "(" to listOf("[", "{", "<"),
        ")" to listOf("]", "}", ">"),
        "/" to listOf("\\"),
        "0" to listOf("º", "°"),
        "+" to listOf("±"),
        "=" to listOf("≠", "≈"),
        "&" to listOf("§"),
        "%" to listOf("‰"),
    )
    private val periodAlts = listOf("!", "?", ",", ":", ";", "-", "'", "\"", "(", ")", "…")

    private fun ch(c: String, lang: String, digit: String? = null): Key {
        val base = (if (lang == "pt") ptAlts else enAlts)[c] ?: emptyList()
        val alts = if (digit != null) base + digit else base
        return Key(c, 0, 1f, alts, digit)
    }

    private fun sym(c: String, w: Float = 1f) = Key(c, 0, w, symAlts[c] ?: emptyList())

    var showGlobe = true

    private fun bottom(first: Key): List<Key> = listOf(first) +
        (if (showGlobe) listOf(Key("globe", K.GLOBE, 1f)) else emptyList()) + listOf(
        Key(",", 0, 1f),
        Key(" ", K.SPACE, if (showGlobe) 4f else 5f),
        Key(".", 0, 1f, periodAlts),
        Key("enter", K.ENTER, 1.5f),
    )

    fun build(layer: Layer, numberRow: Boolean, lang: String): List<List<Key>> {
        val rows = ArrayList<List<Key>>()
        val digits = "1234567890"
        when (layer) {
            Layer.LETTERS -> {
                if (numberRow) rows += digits.map { Key(it.toString(), 0, 1f, symAlts[it.toString()] ?: emptyList()) }
                val r1 = "qwertyuiop"
                rows += r1.mapIndexed { i, c -> ch(c.toString(), lang, if (numberRow) null else digits[i].toString()) }
                val r2 = "asdfghjkl"
                rows += listOf(Key("", K.SPACER, 0.5f)) + r2.map { ch(it.toString(), lang) } + listOf(Key("", K.SPACER, 0.5f))
                val r3 = "zxcvbnm"
                rows += listOf(Key("shift", K.SHIFT, 1.5f)) + r3.map { ch(it.toString(), lang) } + listOf(Key("delete", K.DELETE, 1.5f))
                rows += bottom(Key("?123", K.SYM, 1.5f))
            }
            Layer.SYMBOLS -> {
                rows += digits.map { sym(it.toString()) }
                rows += "@#\$_&-+()/".map { sym(it.toString()) }
                rows += listOf(Key("=\\<", K.SYM2, 1.5f)) + "*\"':;!?".map { sym(it.toString()) } + listOf(Key("delete", K.DELETE, 1.5f))
                rows += bottom(Key("ABC", K.ABC, 1.5f))
            }
            Layer.SYMBOLS2 -> {
                rows += "[]{}#%^*+=".map { sym(it.toString()) }
                rows += "_\\|~<>€£¥•".map { sym(it.toString()) }
                rows += listOf(Key("?123", K.SYM, 1.5f)) + ".,?!'".map { sym(it.toString(), 1.4f) } + listOf(Key("delete", K.DELETE, 1.5f))
                rows += bottom(Key("ABC", K.ABC, 1.5f))
            }
        }
        return rows
    }
}
