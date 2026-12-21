package com.joojdevs.keys

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Tela de ajustes e de ativação do teclado (feita só com Views, sem dependências extras). */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var statusEnable: TextView
    private lateinit var statusSelect: TextView
    private val ink = Color.parseColor("#1B1B1E")
    private val muted = Color.parseColor("#6B6B75")
    private val brand = Color.parseColor("#3D5AFE")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.statusBarColor = Color.parseColor("#F4F5F9")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(20f), dpi(24f), dpi(20f), dpi(32f))
        }
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#F4F5F9")); addView(root) }
        setContentView(scroll)

        root.addView(text("JoojKeys", 30f, ink, bold = true))
        root.addView(text("Teclado simples, com corretor offline, balões de letra e ferramentas.", 15f, muted).pad(bottom = 16f))

        // --- ativar
        root.addView(section("Ativar"))
        statusEnable = text("", 14f, muted)
        root.addView(statusEnable)
        root.addView(button("1. Ativar o JoojKeys nas configurações") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        statusSelect = text("", 14f, muted).pad(top = 8f)
        root.addView(statusSelect)
        root.addView(button("2. Escolher o JoojKeys como teclado") {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        })
        root.addView(EditText(this).apply {
            hint = "Toque aqui para testar o teclado"
            setPadding(dpi(14f), dpi(12f), dpi(14f), dpi(12f))
            background = roundBg(Color.WHITE, dp(12f))
        }, lp(top = 12f))

        // --- digitação
        root.addView(section("Digitação"))
        root.addView(switch("Corretor automático", "Corrige ao apertar espaço; apagar logo depois desfaz", prefs.autocorrect) { prefs.autocorrect = it })
        root.addView(switch("Sugestões de palavras", "Barra com 3 sugestões acima das teclas", prefs.suggestions) { prefs.suggestions = it })
        root.addView(switch("Aprender o que eu digito", "Palavras e pares ficam só neste aparelho", prefs.learn) { prefs.learn = it })
        root.addView(switch("Maiúscula automática", "No começo das frases", prefs.autoCap) { prefs.autoCap = it })
        root.addView(switch("Dois espaços viram ponto", null, prefs.doubleSpacePeriod) { prefs.doubleSpacePeriod = it })
        root.addView(switch("Deslizar para digitar", "Passe o dedo pelas letras sem soltar", prefs.gestureTyping) { prefs.gestureTyping = it })
        root.addView(switch("Botão de idioma (globo)", "Se desligar, segure o espaço para trocar de idioma", prefs.showGlobe) { prefs.showGlobe = it })
        root.addView(switch("Linha de números", "Mostra 1 2 3… sempre em cima", prefs.numberRow) { prefs.numberRow = it })
        root.addView(switch("Deslizar na barra de espaço move o cursor", null, prefs.spaceSwipe) { prefs.spaceSwipe = it })

        // --- visual
        root.addView(section("Aparência"))
        root.addView(switch("Balão ao tocar na letra", "Estilo iPhone", prefs.keyPreview) { prefs.keyPreview = it })
        root.addView(switch("Vibração ao digitar", null, prefs.haptic) { prefs.haptic = it })
        root.addView(text("Tema", 15f, ink, bold = true).pad(top = 10f))
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        listOf("Sistema" to 0, "Claro" to 1, "Escuro" to 2).forEach { (label, v) ->
            group.addView(RadioButton(this).apply { text = label; id = 1000 + v; isChecked = prefs.theme == v; setTextColor(ink) })
        }
        group.setOnCheckedChangeListener { _, id -> prefs.theme = id - 1000 }
        root.addView(group)
        root.addView(text("Altura das teclas: ${prefs.heightPct}%", 15f, ink, bold = true).pad(top = 10f).also { heightLabel = it })
        root.addView(SeekBar(this).apply {
            max = 50; progress = prefs.heightPct - 80
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    prefs.heightPct = 80 + p; heightLabel.text = "Altura das teclas: ${80 + p}%"
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })

        // --- ferramentas / privacidade
        root.addView(section("Ferramentas e privacidade"))
        root.addView(switch("Histórico da área de transferência", "Guarda o que você copiou (itens sensíveis são ignorados)", prefs.clipboardHistory) { prefs.clipboardHistory = it })
        root.addView(button("Esquecer palavras aprendidas") {
            prefs.clearLearnedTs = System.currentTimeMillis()
            Toast.makeText(this, "Pronto! Será apagado na próxima vez que o teclado abrir.", Toast.LENGTH_LONG).show()
        })
        root.addView(button("Limpar histórico da área de transferência") {
            prefs.clearClipboardTs = System.currentTimeMillis()
            Toast.makeText(this, "Pronto! Será apagado na próxima vez que o teclado abrir.", Toast.LENGTH_LONG).show()
        })

        root.addView(section("Sobre"))
        root.addView(text(
            "A tradução usa o ML Kit do Google e funciona no aparelho: a internet só é usada uma vez para baixar cada idioma (≈30 MB). " +
                "O texto que você digita nunca sai do celular.\n\n" +
                "Dicionários: projeto wordfreq (CC BY-SA 4.0).", 13f, muted))
    }

    private lateinit var heightLabel: TextView

    override fun onResume() {
        super.onResume()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: ""
        val selected = current.startsWith("$packageName/")
        statusEnable.text = if (enabled) "✅ Ativado" else "⬜ Ainda não ativado"
        statusSelect.text = if (selected) "✅ Em uso" else "⬜ Ainda não é o teclado atual"
    }

    // ---------------------------------------------------------------- helpers de UI

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun dpi(v: Float) = (dp(v) + 0.5f).toInt()

    private fun lp(top: Float = 0f, bottom: Float = 0f) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also {
            it.topMargin = dpi(top); it.bottomMargin = dpi(bottom)
        }

    private fun TextView.pad(top: Float = 0f, bottom: Float = 0f): TextView {
        setPadding(paddingLeft, dpi(top), paddingRight, dpi(bottom)); return this
    }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun section(s: String) = text(s.uppercase(), 12f, brand, bold = true).pad(top = 26f, bottom = 6f)

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; setTextColor(Color.WHITE)
        background = roundBg(brand, dp(12f))
        setOnClickListener { onClick() }
        layoutParams = lp(top = 8f)
    }

    private fun switch(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dpi(8f), 0, dpi(8f))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text(title, 16f, ink))
        if (sub != null) col.addView(text(sub, 12f, muted))
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Switch(this).apply { isChecked = checked; setOnCheckedChangeListener { _, v -> onChange(v) } })
        return row
    }
}
