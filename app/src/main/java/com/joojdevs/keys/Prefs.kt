package com.joojdevs.keys

import android.content.Context
import android.content.SharedPreferences
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

private class BoolPref(val sp: SharedPreferences, val k: String, val d: Boolean) : ReadWriteProperty<Any?, Boolean> {
    override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getBoolean(k, d)
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) { sp.edit().putBoolean(k, value).apply() }
}

private class IntPref(val sp: SharedPreferences, val k: String, val d: Int) : ReadWriteProperty<Any?, Int> {
    override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getInt(k, d)
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) { sp.edit().putInt(k, value).apply() }
}

private class StrPref(val sp: SharedPreferences, val k: String, val d: String) : ReadWriteProperty<Any?, String> {
    override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getString(k, d) ?: d
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) { sp.edit().putString(k, value).apply() }
}

private class LongPref(val sp: SharedPreferences, val k: String, val d: Long) : ReadWriteProperty<Any?, Long> {
    override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getLong(k, d)
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: Long) { sp.edit().putLong(k, value).apply() }
}

/** Todas as configurações do teclado. Leitura sempre "ao vivo" (SharedPreferences fica em cache na memória). */
class Prefs(ctx: Context) {
    private val sp: SharedPreferences = ctx.applicationContext.getSharedPreferences("joojkeys", Context.MODE_PRIVATE)

    var haptic by BoolPref(sp, "haptic", true)
    var hapticPct by IntPref(sp, "hapticPct", 50)        // 1..100
    var keySound by BoolPref(sp, "keySound", true)
    var soundPct by IntPref(sp, "soundPct", 50)          // 1..100
    var keyPreview by BoolPref(sp, "keyPreview", true)
    var autocorrect by BoolPref(sp, "autocorrect", true)
    var suggestions by BoolPref(sp, "suggestions", true)
    var learn by BoolPref(sp, "learn", true)
    var autoCap by BoolPref(sp, "autoCap", true)
    var numberRow by BoolPref(sp, "numberRow", false)
    var numberRowLand by BoolPref(sp, "numberRowLand", false)   // deitado
    var showGlobe by BoolPref(sp, "showGlobe", true)
    var gestureTyping by BoolPref(sp, "gestureTyping", true)
    var clipboardHistory by BoolPref(sp, "clipboardHistory", true)
    var spaceSwipe by BoolPref(sp, "spaceSwipe", true)
    var doubleSpacePeriod by BoolPref(sp, "doubleSpacePeriod", true)

    var screenshots by BoolPref(sp, "screenshots", true)

    /** Ver [Themes]: 0 = seguir o sistema, 1 = claro, 2 = escuro, 3 = foto, 10+ = cores prontas */
    var theme by IntPref(sp, "theme", 0)
    /** Cor de destaque (0 = a do tema) */
    var accent by IntPref(sp, "accent", 0)

    // tema com foto
    var photoTs by LongPref(sp, "photoTs", 0L)
    var photoDim by IntPref(sp, "photoDim", 30)          // 0..80 %
    var photoPos by IntPref(sp, "photoPos", 50)          // 0 = topo da foto, 100 = base
    var photoPosLand by IntPref(sp, "photoPosLand", 50)  // o mesmo, deitado
    var photoKeys by IntPref(sp, "photoKeys", 50)        // opacidade das teclas, 0..100 %
    var photoDark by BoolPref(sp, "photoDark", true)     // teclas escuras ou claras

    /** Altura das teclas em % ([HEIGHT_MIN]..[HEIGHT_MAX]), separada para em pé e deitado */
    var heightPct by IntPref(sp, "heightPct", 100)
    var heightPctLand by IntPref(sp, "heightPctLand", 100)
    /** Margem de cada lado com o celular deitado, em % da largura (0..[MARGIN_MAX]) */
    var marginLand by IntPref(sp, "marginLand", 11)
    /** Botões escondidos da barra, separados por vírgula (ids de [TopBar]) */
    private var hiddenToolsRaw by StrPref(sp, "hiddenTools", "")
    var hiddenTools: Set<Int>
        get() = hiddenToolsRaw.split(',').mapNotNull { it.toIntOrNull() }.toSet()
        set(v) { hiddenToolsRaw = v.sorted().joinToString(",") }

    /** Tamanho do balão em % (80..140) */
    var balloonPct by IntPref(sp, "balloonPct", 100)

    /** "pt" ou "en" */
    var recentEmoji by StrPref(sp, "recentEmoji", "")
    var language by StrPref(sp, "language", "pt")
    var translateFrom by StrPref(sp, "translateFrom", "pt")
    var translateTo by StrPref(sp, "translateTo", "en")

    /** Carimbos de "limpar" gravados pelas configurações; o teclado observa. */
    var clearLearnedTs by LongPref(sp, "clearLearnedTs", 0L)
    var clearClipboardTs by LongPref(sp, "clearClipboardTs", 0L)
    var appliedClearLearnedTs by LongPref(sp, "appliedClearLearnedTs", 0L)
    var appliedClearClipboardTs by LongPref(sp, "appliedClearClipboardTs", 0L)

    /** Muda quando qualquer coisa do visual muda. */
    fun themeSig(night: Boolean, land: Boolean) = "${land && theme == Themes.PHOTO}|$photoPosLand|$theme|$accent|$photoTs|$photoDim|$photoPos|$photoKeys|$photoDark|${theme == 0 && night}"

    fun listen(l: SharedPreferences.OnSharedPreferenceChangeListener) = sp.registerOnSharedPreferenceChangeListener(l)
    fun unlisten(l: SharedPreferences.OnSharedPreferenceChangeListener) = sp.unregisterOnSharedPreferenceChangeListener(l)

    companion object {
        const val HEIGHT_MIN = 70
        const val HEIGHT_MAX = 150
        const val MARGIN_MAX = 30
        val THEME_KEYS = setOf("theme", "accent", "photoTs", "photoDim", "photoPos", "photoPosLand", "photoKeys", "photoDark")
    }
}
