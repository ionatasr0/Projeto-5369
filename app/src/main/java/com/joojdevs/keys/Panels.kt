package com.joojdevs.keys

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputConnection
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.common.model.DownloadConditions

/** O que os painéis precisam do teclado. */
interface PanelHost {
    fun connection(): InputConnection?
    fun commit(text: String)
    fun sendKey(code: Int, meta: Int = 0)
    fun closePanel()
}

private val uiHandler = Handler(Looper.getMainLooper())

/** Botão que repete a ação enquanto está pressionado (setas, apagar). */
@SuppressLint("ClickableViewAccessibility")
fun View.setRepeatAction(action: () -> Unit) {
    var repeater: Runnable? = null
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                v.isPressed = true
                action()
                val r = object : Runnable { override fun run() { action(); uiHandler.postDelayed(this, 55) } }
                repeater = r
                uiHandler.postDelayed(r, 380)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.isPressed = false
                repeater?.let { uiHandler.removeCallbacks(it) }
                repeater = null
            }
        }
        true
    }
}

/** Ícone clicável. */
class IconButton(ctx: Context, var kind: Int, var tint: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        p.color = tint
        Icons.draw(c, kind, width / 2f, height / 2f, context.dp(20f), p)
    }
}

fun makeChip(ctx: Context, theme: KbTheme, text: String, accent: Boolean = false): TextView = TextView(ctx).apply {
    this.text = text
    gravity = Gravity.CENTER
    textSize = 14f
    typeface = Typeface.DEFAULT_BOLD
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
    setPadding(ctx.dpi(8f), 0, ctx.dpi(8f), 0)
    applyChipStyle(theme, accent)
}

fun TextView.applyChipStyle(theme: KbTheme, accent: Boolean) {
    setTextColor(if (accent) theme.onAccent else theme.text)
    setPressable(if (accent) theme.accent else theme.key, if (accent) theme.accent and 0xCCFFFFFF.toInt() else theme.keyPressed, context.dp(10f))
}

/** Base dos painéis: cabeçalho com título e botão ABC para voltar às teclas. */
abstract class Panel(ctx: Context, protected val theme: KbTheme, protected val host: PanelHost, title: String) : LinearLayout(ctx) {
    protected val headerExtra = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    protected val body = FrameLayout(ctx)

    init {
        orientation = VERTICAL
        setBackgroundColor(theme.bg)
        val header = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(ctx).apply {
            text = title; setTextColor(theme.hint); textSize = 14f; typeface = Typeface.DEFAULT_BOLD
            setPadding(ctx.dpi(14f), 0, 0, 0)
        }, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        header.addView(headerExtra, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val abc = makeChip(ctx, theme, "ABC").apply { setOnClickListener { host.closePanel() } }
        header.addView(abc, LayoutParams(ctx.dpi(60f), ViewGroup.LayoutParams.MATCH_PARENT).also { it.setMargins(ctx.dpi(4f), ctx.dpi(4f), ctx.dpi(6f), ctx.dpi(4f)) })
        addView(header, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dpi(40f)))
        addView(body, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    open fun onShow() {}
    open fun onHide() {}
}

// ====================================================================== Área de transferência

class ClipboardPanel(ctx: Context, theme: KbTheme, host: PanelHost, private val store: ClipboardStore, private val enabled: () -> Boolean) :
    Panel(ctx, theme, host, "Área de transferência") {

    private val list = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(ctx.dpi(8f), ctx.dpi(2f), ctx.dpi(8f), ctx.dpi(8f)) }

    init {
        val clear = makeChip(ctx, theme, "Limpar").apply { setOnClickListener { store.clearUnpinned(); rebuild() } }
        headerExtra.addView(clear, LayoutParams(ctx.dpi(64f), ViewGroup.LayoutParams.MATCH_PARENT).also { it.setMargins(0, ctx.dpi(4f), 0, ctx.dpi(4f)) })
        val sv = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(list) }
        body.addView(sv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    override fun onShow() = rebuild()

    private fun rebuild() {
        list.removeAllViews()
        val ctx = context
        if (!enabled()) { list.addView(note("O histórico está desligado nos ajustes do teclado.")); return }
        val items = store.sorted()
        if (items.isEmpty()) { list.addView(note("Nada copiado ainda. Copie um texto e ele aparece aqui.")); return }
        for (item in items) {
            val row = LinearLayout(ctx).apply {
                orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPressable(theme.card, theme.cardPressed, ctx.dp(10f))
                setOnClickListener { host.commit(item.text); host.closePanel() }
            }
            row.addView(TextView(ctx).apply {
                text = item.text; setTextColor(theme.text); textSize = 15f; maxLines = 3; ellipsize = TextUtils.TruncateAt.END
                setPadding(ctx.dpi(12f), ctx.dpi(8f), ctx.dpi(4f), ctx.dpi(8f))
            }, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val pin = IconButton(ctx, if (item.pinned) Icons.PIN_ON else Icons.PIN, if (item.pinned) theme.accent else theme.hint)
            pin.setOnClickListener { _ -> store.togglePin(item); rebuild() }
            row.addView(pin, LayoutParams(ctx.dpi(40f), ctx.dpi(40f)))
            val del = IconButton(ctx, Icons.TRASH, theme.hint)
            del.setOnClickListener { _ -> store.remove(item); rebuild() }
            row.addView(del, LayoutParams(ctx.dpi(40f), ctx.dpi(40f)))
            list.addView(row, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { lp -> lp.bottomMargin = ctx.dpi(6f) })
        }
    }

    private fun note(s: String) = TextView(context).apply {
        text = s; setTextColor(theme.hint); textSize = 14f; gravity = Gravity.CENTER
        setPadding(context.dpi(16f), context.dpi(40f), context.dpi(16f), 0)
    }
}

// ====================================================================== Tradução

class TranslatePanel(ctx: Context, theme: KbTheme, host: PanelHost, private val prefs: Prefs) :
    Panel(ctx, theme, host, "Traduzir") {

    companion object {
        val LANGS = listOf(
            "pt" to "Português", "en" to "English", "es" to "Español", "fr" to "Français",
            "de" to "Deutsch", "it" to "Italiano", "ja" to "日本語", "ko" to "한국어",
            "zh" to "中文", "ru" to "Русский", "ar" to "العربية", "tr" to "Türkçe",
        )
        fun nameOf(code: String) = LANGS.firstOrNull { it.first == code }?.second ?: code
    }

    private var source = ""
    private var beforeLen = 0
    private var afterLen = 0
    private var fromSelection = false
    private var result = ""
    private var translator: Translator? = null
    private var requestId = 0

    private val fromChip = makeChip(ctx, theme, "")
    private val toChip = makeChip(ctx, theme, "")
    private val origView = TextView(ctx).apply { setTextColor(theme.hint); textSize = 14f; maxLines = 3; ellipsize = TextUtils.TruncateAt.END }
    private val resultView = TextView(ctx).apply { setTextColor(theme.text); textSize = 17f }
    private val statusView = TextView(ctx).apply { setTextColor(theme.hint); textSize = 12f }
    private val translateBtn = makeChip(ctx, theme, "Traduzir", true)
    private val replaceBtn = makeChip(ctx, theme, "Substituir")
    private val copyBtn = makeChip(ctx, theme, "Copiar")
    private val picker = LinearLayout(ctx)
    private var pickingFrom = true

    init {
        val main = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(ctx.dpi(8f), 0, ctx.dpi(8f), ctx.dpi(6f)) }
        val langRow = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        langRow.addView(fromChip, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        val swap = makeChip(ctx, theme, "⇄").apply { setOnClickListener { swapLangs() } }
        langRow.addView(swap, LayoutParams(ctx.dpi(48f), ViewGroup.LayoutParams.MATCH_PARENT).also { it.setMargins(ctx.dpi(6f), 0, ctx.dpi(6f), 0) })
        langRow.addView(toChip, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        main.addView(langRow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dpi(38f)))

        val texts = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(ctx.dpi(4f), ctx.dpi(6f), ctx.dpi(4f), 0) }
        texts.addView(origView)
        texts.addView(resultView, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = ctx.dpi(6f) })
        val sv = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(texts) }
        main.addView(sv, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        main.addView(statusView, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.setMargins(ctx.dpi(4f), 0, 0, ctx.dpi(4f)) })

        val btns = LinearLayout(ctx).apply { orientation = HORIZONTAL }
        for (b in listOf(translateBtn, replaceBtn, copyBtn)) {
            btns.addView(b, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).also { it.setMargins(ctx.dpi(3f), 0, ctx.dpi(3f), 0) })
        }
        main.addView(btns, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dpi(42f)))

        // seletor de idioma (aparece por cima)
        picker.orientation = VERTICAL
        picker.setBackgroundColor(theme.bg)
        picker.visibility = GONE
        picker.setPadding(ctx.dpi(8f), ctx.dpi(4f), ctx.dpi(8f), ctx.dpi(6f))

        body.addView(main, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        body.addView(picker, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        fromChip.setOnClickListener { openPicker(true) }
        toChip.setOnClickListener { openPicker(false) }
        translateBtn.setOnClickListener { translate() }
        replaceBtn.setOnClickListener { replace() }
        copyBtn.setOnClickListener { copy() }
        refreshChips()
    }

    private fun refreshChips() {
        fromChip.text = nameOf(prefs.translateFrom) + " ▾"
        toChip.text = nameOf(prefs.translateTo) + " ▾"
    }

    private fun swapLangs() {
        val f = prefs.translateFrom
        prefs.translateFrom = prefs.translateTo
        prefs.translateTo = f
        refreshChips(); result = ""; resultView.text = ""; statusView.text = ""
    }

    private fun openPicker(from: Boolean) {
        pickingFrom = from
        picker.removeAllViews()
        val ctx = context
        for (rowItems in LANGS.chunked(4)) {
            val row = LinearLayout(ctx).apply { orientation = HORIZONTAL }
            for ((code, name) in rowItems) {
                val selected = code == (if (from) prefs.translateFrom else prefs.translateTo)
                val chip = makeChip(ctx, theme, name, selected)
                chip.setOnClickListener {
                    if (pickingFrom) prefs.translateFrom = code else prefs.translateTo = code
                    picker.visibility = GONE
                    refreshChips(); result = ""; resultView.text = ""; statusView.text = ""
                }
                row.addView(chip, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).also { it.setMargins(ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f)) })
            }
            picker.addView(row, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        picker.visibility = VISIBLE
    }

    override fun onShow() {
        picker.visibility = GONE
        result = ""; resultView.text = ""; statusView.text = ""
        val ic = host.connection()
        source = ""; beforeLen = 0; afterLen = 0; fromSelection = false
        if (ic != null) {
            val sel = ic.getSelectedText(0)?.toString()
            if (!sel.isNullOrEmpty()) {
                source = sel; fromSelection = true
            } else {
                val b = ic.getTextBeforeCursor(2000, 0)?.toString() ?: ""
                val a = ic.getTextAfterCursor(2000, 0)?.toString() ?: ""
                source = b + a; beforeLen = b.length; afterLen = a.length
            }
        }
        origView.text = if (source.isBlank()) "Escreva um texto no campo (ou selecione um trecho) e abra a tradução." else source.trim()
        statusView.text = if (source.isBlank()) "" else if (fromSelection) "Traduzindo o trecho selecionado" else "Traduzindo o texto do campo"
    }

    override fun onHide() { closeTranslator() }

    private fun closeTranslator() { try { translator?.close() } catch (_: Exception) { }; translator = null }

    private fun translate() {
        val from = prefs.translateFrom
        val to = prefs.translateTo
        if (source.isBlank()) { statusView.text = "Não há texto para traduzir."; return }
        if (from == to) { statusView.text = "Escolha idiomas diferentes."; return }
        closeTranslator()
        val id = ++requestId
        val t = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build())
        translator = t
        statusView.text = "Preparando o idioma… (na primeira vez baixa ≈30 MB)"
        t.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener {
                if (id != requestId) return@addOnSuccessListener
                statusView.text = "Traduzindo…"
                t.translate(source)
                    .addOnSuccessListener { out ->
                        if (id != requestId) return@addOnSuccessListener
                        result = out; resultView.text = out; statusView.text = "Pronto — tradução feita no aparelho"
                    }
                    .addOnFailureListener { if (id == requestId) statusView.text = "Não consegui traduzir esse texto." }
            }
            .addOnFailureListener { if (id == requestId) statusView.text = "Não foi possível baixar o idioma. Verifique a internet e se o Google Play Services está ativo." }
    }

    private fun replace() {
        if (result.isEmpty()) return
        val ic = host.connection() ?: return
        ic.beginBatchEdit()
        if (!fromSelection) ic.deleteSurroundingText(beforeLen, afterLen)
        ic.commitText(result, 1)
        ic.endBatchEdit()
        host.closePanel()
    }

    private fun copy() {
        if (result.isEmpty()) return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("tradução", result))
        statusView.text = "Copiado"
    }
}

// ====================================================================== Modo de edição de texto

class EditPanel(ctx: Context, theme: KbTheme, host: PanelHost) : Panel(ctx, theme, host, "Edição de texto") {

    private var selecting = false
    private lateinit var selectChip: TextView

    init {
        val grid = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(ctx.dpi(5f), 0, ctx.dpi(5f), ctx.dpi(6f)) }
        fun row(vararg cells: View) {
            val r = LinearLayout(ctx).apply { orientation = HORIZONTAL }
            for (c in cells) r.addView(c, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).also { it.setMargins(ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f)) })
            grid.addView(r, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        fun tap(label: String, accent: Boolean = false, action: () -> Unit): TextView =
            makeChip(ctx, theme, label, accent).apply { setOnClickListener { action() } }
        fun hold(label: String, action: () -> Unit): TextView =
            makeChip(ctx, theme, label).apply { textSize = 20f; setRepeatAction(action) }

        selectChip = tap("Selecionar") { selecting = !selecting; selectChip.applyChipStyle(theme, selecting) }

        row(
            tap("Tudo") { menu(android.R.id.selectAll) },
            tap("Recortar") { menu(android.R.id.cut) },
            tap("Copiar") { menu(android.R.id.copy) },
            tap("Colar") { menu(android.R.id.paste) },
        )
        row(
            tap("Início") { key(KeyEvent.KEYCODE_MOVE_HOME) },
            hold("↑") { key(KeyEvent.KEYCODE_DPAD_UP) },
            tap("Fim") { key(KeyEvent.KEYCODE_MOVE_END) },
            tap("Desfazer") { host.sendKey(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON) },
        )
        row(
            hold("←") { key(KeyEvent.KEYCODE_DPAD_LEFT) },
            selectChip,
            hold("→") { key(KeyEvent.KEYCODE_DPAD_RIGHT) },
            tap("Refazer") { host.sendKey(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON) },
        )
        row(
            hold("◂ palavra") { key(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.META_CTRL_ON) },
            hold("↓") { key(KeyEvent.KEYCODE_DPAD_DOWN) },
            hold("palavra ▸") { key(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.META_CTRL_ON) },
            makeChip(ctx, theme, "⌫").apply { textSize = 20f; setRepeatAction { host.sendKey(KeyEvent.KEYCODE_DEL) } },
        )
        body.addView(grid, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun key(code: Int, extraMeta: Int = 0) {
        host.sendKey(code, extraMeta or (if (selecting) KeyEvent.META_SHIFT_ON else 0))
    }

    private fun menu(id: Int) { host.connection()?.performContextMenuAction(id) }

    override fun onShow() { selecting = false; selectChip.applyChipStyle(theme, false) }
}

// ====================================================================== Emojis

object EmojiData {
    private fun l(s: String) = s.split(" ").filter { it.isNotEmpty() }

    val categories: List<Pair<String, List<String>>> = listOf(
        "🕘" to emptyList(),   // recentes (preenchido na hora)
        "😀" to l("😀 😃 😄 😁 😆 😅 😂 🤣 🥲 ☺️ 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😗 😙 😚 😋 😛 😝 😜 🤪 🤨 🧐 🤓 😎 🤩 🥳 😏 😒 😞 😔 😟 😕 🙁 ☹️ 😣 😖 😫 😩 🥺 😢 😭 😤 😠 😡 🤬 🤯 😳 🥵 🥶 😱 😨 😰 😥 😓 🤗 🤔 🤭 🤫 🤥 😶 😐 😑 😬 🙄 😯 😦 😧 😮 😲 🥱 😴 🤤 😪 😵 🤐 🥴 🤢 🤮 🤧 😷 🤒 🤕 🤑 🤠 😈 👿 👹 👺 🤡 💩 👻 💀 ☠️ 👽 👾 🤖 🎃"),
        "👍" to l("👋 🤚 🖐️ ✋ 🖖 👌 🤌 🤏 ✌️ 🤞 🤟 🤘 🤙 👈 👉 👆 🖕 👇 ☝️ 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 👐 🤲 🤝 🙏 ✍️ 💅 🤳 💪 🦾 🦵 🦶 👂 👃 🧠 👀 👁️ 👅 👄 💋 👶 🧒 👦 👧 🧑 👱 👨 👩 🧓 👴 👵 🙍 🙎 🙅 🙆 💁 🙋 🙇 🤦 🤷 👮 💂 👷 🤴 👸 🦸 🦹 🧙 🧚 🧛 🧟 🧞 🧜 🧝 🏃 🚶 💃 🕺 👯 🧘"),
        "❤️" to l("❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❣️ 💕 💞 💓 💗 💖 💘 💝 💟 ☮️ ✝️ ☪️ ☯️ 🔥 ✨ ⭐ 🌟 💫 💥 💢 💦 💨 💤 🎉 🎊 💯 ✅ ❌ ❓ ❗ ‼️ ⚠️ 🚫 ♻️ ➕ ➖ ✖️ ➗ ➡️ ⬅️ ⬆️ ⬇️ ↩️ 🔁 🔔 🔕 🎵 🎶 ✔️ ☑️ 🔴 🟠 🟡 🟢 🔵 🟣 ⚫ ⚪ 🟤 🔺 🔻 💲 ™️ ©️ ®️"),
        "🐶" to l("🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🙈 🙉 🙊 🐔 🐧 🐦 🐤 🦆 🦅 🦉 🦇 🐺 🐗 🐴 🦄 🐝 🐛 🦋 🐌 🐞 🐜 🐢 🐍 🦎 🐙 🦑 🦐 🦀 🐠 🐟 🐬 🐳 🐋 🦈 🐊 🐅 🐆 🦓 🦍 🐘 🦛 🦏 🐪 🦒 🐄 🐎 🐖 🐑 🐐 🦌 🐕 🐩 🐈 🐓 🦃 🐇 🌵 🎄 🌲 🌳 🌴 🌱 🌿 ☘️ 🍀 🍁 🍂 🍃 🌺 🌻 🌹 🌷 🌼 🌸 💐 🍄 🌎 🌍 🌙 ☀️ ⛅ ☁️ ❄️ ☃️ 🌈 ⚡ 🌊"),
        "🍕" to l("🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🥑 🍆 🥔 🥕 🌽 🌶️ 🥒 🥦 🧄 🧅 🍞 🥐 🥖 🧀 🥚 🍳 🥞 🥓 🥩 🍗 🍖 🌭 🍔 🍟 🍕 🥪 🌮 🌯 🥗 🍝 🍜 🍲 🍛 🍣 🍱 🥟 🍤 🍙 🍚 🍦 🍧 🍨 🍩 🍪 🎂 🍰 🧁 🍫 🍬 🍭 🍮 🍯 🍼 🥛 ☕ 🍵 🥤 🍺 🍻 🥂 🍷 🍸 🍹 🍾 🧊"),
        "⚽" to l("⚽ 🏀 🏈 ⚾ 🎾 🏐 🏉 🎱 🏓 🏸 🥊 🥋 🎯 ⛳ 🎣 🎮 🕹️ 🎲 🧩 🎭 🎨 🎬 🎤 🎧 🎸 🎹 🥁 🎺 🎷 🏆 🥇 🥈 🥉 🏅 📱 💻 ⌨️ 🖥️ 🖨️ 🖱️ 💾 📷 📹 📺 📻 ⏰ ⌚ 🔋 🔌 💡 🔦 📚 📖 📝 ✏️ 📌 📎 ✂️ 🔒 🔓 🔑 🔨 🔧 ⚙️ 💰 💳 💎 🎁 🎈 📦 ✉️ 🚗 🚕 🚌 🚓 🚑 🚒 🚲 🛵 🏍️ ✈️ 🚀 🚁 ⛵ 🚢 🏠 🏫 🏥 🏢 🌆 🌃 ⛪"),
    )
}

class EmojiPanel(ctx: Context, theme: KbTheme, host: PanelHost, private val prefs: Prefs) : Panel(ctx, theme, host, "Emojis") {

    private val cols = if (ctx.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) 12 else 8
    private val grid = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(ctx.dpi(4f), 0, ctx.dpi(4f), ctx.dpi(4f)) }
    private val scroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(grid) }
    private val tabs = LinearLayout(ctx).apply { orientation = HORIZONTAL }
    private var current = 1

    init {
        val del = makeChip(ctx, theme, "⌫").apply { textSize = 18f; setRepeatAction { host.sendKey(KeyEvent.KEYCODE_DEL) } }
        headerExtra.addView(del, LayoutParams(ctx.dpi(56f), ViewGroup.LayoutParams.MATCH_PARENT).also { it.setMargins(0, ctx.dpi(4f), 0, ctx.dpi(4f)) })
        val col = LinearLayout(ctx).apply { orientation = VERTICAL }
        col.addView(scroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        col.addView(tabs, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dpi(40f)))
        body.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        for ((i, cat) in EmojiData.categories.withIndex()) {
            val t = TextView(ctx).apply {
                text = cat.first; textSize = 18f; gravity = Gravity.CENTER
                setOnClickListener { select(i) }
            }
            tabs.addView(t, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
    }

    private fun recents() = prefs.recentEmoji.split(" ").filter { it.isNotEmpty() }

    override fun onShow() { select(if (recents().isNotEmpty()) 0 else 1) }

    private fun select(i: Int) {
        current = i
        for (k in 0 until tabs.childCount) {
            tabs.getChildAt(k).background = if (k == i) roundBg((theme.accent and 0x00FFFFFF) or 0x33000000, context.dp(10f)) else null
        }
        val list = if (i == 0) recents() else EmojiData.categories[i].second
        grid.removeAllViews()
        val ctx = context
        if (list.isEmpty()) {
            grid.addView(TextView(ctx).apply {
                text = "Os emojis que você usar aparecem aqui."; setTextColor(theme.hint); textSize = 14f; gravity = Gravity.CENTER
                setPadding(0, ctx.dpi(40f), 0, 0)
            })
        }
        for (chunk in list.chunked(cols)) {
            val row = LinearLayout(ctx).apply { orientation = HORIZONTAL }
            for (e in chunk) row.addView(cell(e), LayoutParams(0, ctx.dpi(44f), 1f))
            repeat(cols - chunk.size) { row.addView(View(ctx), LayoutParams(0, ctx.dpi(44f), 1f)) }
            grid.addView(row)
        }
        scroll.scrollTo(0, 0)
    }

    private fun cell(e: String) = TextView(context).apply {
        text = e; textSize = 24f; gravity = Gravity.CENTER
        setPressable(0x00000000, theme.keyPressed, context.dp(10f))
        setOnClickListener {
            host.commit(e)
            prefs.recentEmoji = (listOf(e) + recents().filter { it != e }).take(32).joinToString(" ")
        }
    }
}
