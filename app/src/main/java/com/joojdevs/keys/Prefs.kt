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
    var keyPreview by BoolPref(sp, "keyPreview", true)
    var autocorrect by BoolPref(sp, "autocorrect", true)
    var suggestions by BoolPref(sp, "suggestions", true)
    var learn by BoolPref(sp, "learn", true)
    var autoCap by BoolPref(sp, "autoCap", true)
    var numberRow by BoolPref(sp, "numberRow", false)
    var showGlobe by BoolPref(sp, "showGlobe", true)
    var gestureTyping by BoolPref(sp, "gestureTyping", true)
    var clipboardHistory by BoolPref(sp, "clipboardHistory", true)
    var spaceSwipe by BoolPref(sp, "spaceSwipe", true)
    var doubleSpacePeriod by BoolPref(sp, "doubleSpacePeriod", true)

    /** 0 = seguir o sistema, 1 = claro, 2 = escuro */
    var theme by IntPref(sp, "theme", 0)

    /** Altura das teclas em % (80..130) */
    var heightPct by IntPref(sp, "heightPct", 100)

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
}
