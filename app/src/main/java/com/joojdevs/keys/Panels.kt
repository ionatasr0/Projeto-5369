package com.joojdevs.keys

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputConnection
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.SeekBar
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
    /** Põe a imagem na conversa (ou copia, se o app não aceitar imagem vinda do teclado). */
    fun sendImage(uri: Uri, mime: String)
    fun openHeight()
    fun openSettings(page: String? = null)
    fun askPhotoAccess()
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
                val r = object : Runnable { override fun run() {
                    if (!v.isPressed || !v.isShown) return       // painel fechou com o dedo na tecla
                    action(); uiHandler.postDelayed(this, 55)
                } }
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
class IconButton(ctx: Context, var kind: Int, var tint: Int, private val size: Float = 20f) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        p.color = tint
        Icons.draw(c, kind, width / 2f, height / 2f, context.dp(size), p)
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
    setPressable(if (accent) theme.accent else theme.card, if (accent) theme.accent and 0xCCFFFFFF.toInt() else theme.cardPressed, context.dp(10f))
}

/** Base dos painéis: cabeçalho com título e botão ABC para voltar às teclas. */
abstract class Panel(ctx: Context, protected val theme: KbTheme, protected val host: PanelHost, title: String) : LinearLayout(ctx) {
    protected val headerExtra = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    protected val body = FrameLayout(ctx)

    init {
        orientation = VERTICAL
        setBackgroundColor(theme.panelBg)
        isClickable = true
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

class ClipboardPanel(
    ctx: Context, theme: KbTheme, host: PanelHost, private val store: ClipboardStore, private val prefs: Prefs,
) : Panel(ctx, theme, host, "Área de transferência") {

    private enum class Filter(val label: String) { ALL("Tudo"), SHOTS("Capturas"), TEXT("Textos"), LINKS("Links"), IMAGES("Imagens"), PINNED("Fixados") }

    private var filter = Filter.ALL
    private var found = Screenshots.Result()
    private val shots get() = found.shots
    private val landscape = ctx.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    private val cols = if (landscape) 4 else 2
    private val tabs = LinearLayout(ctx).apply { orientation = HORIZONTAL; setPadding(ctx.dpi(6f), 0, ctx.dpi(6f), 0) }
    private val list = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(ctx.dpi(6f), 0, ctx.dpi(6f), ctx.dpi(8f)) }
    private val scroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(list) }
    private val clear = makeChip(ctx, theme, "Limpar")
    private val timeFmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale("pt", "BR"))
    private val dayFmt = java.text.SimpleDateFormat("d 'de' MMM", java.util.Locale("pt", "BR"))
    private var confirming = false
    private val unconfirm = Runnable { setConfirming(false) }

    init {
        clear.setOnClickListener {
            if (!confirming) { setConfirming(true); uiHandler.postDelayed(unconfirm, 3000) }
            else { uiHandler.removeCallbacks(unconfirm); setConfirming(false); store.clearUnpinned(); rebuild() }
        }
        headerExtra.addView(clear, LayoutParams(ctx.dpi(104f), ViewGroup.LayoutParams.MATCH_PARENT).also { it.setMargins(0, ctx.dpi(4f), 0, ctx.dpi(4f)) })
        val col = LinearLayout(ctx).apply { orientation = VERTICAL }
        val hs = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(tabs) }
        col.addView(hs, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dpi(38f)))
        col.addView(scroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        body.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun setConfirming(on: Boolean) { confirming = on; clear.text = if (on) "Apagar tudo?" else "Limpar"; clear.applyChipStyle(theme, on) }

    override fun onShow() {
        filter = Filter.ALL
        setConfirming(false)
        store.onChange = { rebuild() }
        rebuild()
        scroll.scrollTo(0, 0)
        if (prefs.screenshots && Screenshots.access(context) != Screenshots.Access.NONE)
            Screenshots.loadAsync(context, 24) { found = it; if (isAttachedToWindow) rebuild() }
        else found = Screenshots.Result()
    }

    override fun onHide() { store.onChange = null; uiHandler.removeCallbacks(unconfirm) }

    private fun rebuild() {
        val ctx = context
        tabs.removeAllViews()
        for (f in Filter.values()) {
            if (f == Filter.SHOTS && !prefs.screenshots) continue
            val t = makeChip(ctx, theme, f.label, f == filter).apply {
                textSize = 13f; setPadding(ctx.dpi(14f), 0, ctx.dpi(14f), 0)
                setOnClickListener { filter = f; rebuild(); scroll.scrollTo(0, 0) }
            }
            tabs.addView(t, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT).also { it.setMargins(ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f)) })
        }
        list.removeAllViews()
        if (filter == Filter.SHOTS) { showShots(); return }
        if (!prefs.clipboardHistory) {
            if (filter == Filter.ALL && prefs.screenshots) shotStrip()
            note("O histórico está desligado.", "Ligar nos ajustes") { host.openSettings("clip") }
            return
        }
        val all = store.items
        when (filter) {
            Filter.ALL -> {
                if (prefs.screenshots) shotStrip()
                section("Fixados", all.filter { it.pinned })
                byDay(all.filter { !it.pinned })
                if (all.isEmpty()) note("Nada copiado ainda. O que você copiar aparece aqui.")
            }
            Filter.PINNED -> { val l = all.filter { it.pinned }; cards(l); if (l.isEmpty()) note("Toque no alfinete de um item para ele nunca sair daqui.") }
            else -> {
                val l = all.filter { when (filter) { Filter.LINKS -> it.isLink; Filter.IMAGES -> it.isImage; else -> !it.isImage && !it.isLink } }
                byDay(l)
                if (l.isEmpty()) note(when (filter) { Filter.LINKS -> "Nenhum link copiado."; Filter.IMAGES -> "Nenhuma imagem copiada."; else -> "Nenhum texto copiado." })
            }
        }
    }

    private fun startOfDay(back: Int) = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        add(java.util.Calendar.DAY_OF_YEAR, -back)
    }.timeInMillis

    private fun byDay(items: List<ClipboardStore.Item>) {
        val today = startOfDay(0); val yesterday = startOfDay(1)
        section("Hoje", items.filter { it.time >= today })
        section("Ontem", items.filter { it.time in yesterday until today })
        section("Mais antigos", items.filter { it.time < yesterday })
    }

    private fun title(s: String) {
        list.addView(TextView(context).apply {
            text = s; setTextColor(theme.hint); textSize = 12f; typeface = Typeface.DEFAULT_BOLD
            setPadding(context.dpi(6f), context.dpi(8f), 0, context.dpi(2f))
        })
    }

    private fun section(name: String, items: List<ClipboardStore.Item>) { if (items.isNotEmpty()) { title(name); cards(items) } }

    /** Cartões em colunas; cada um vai para a coluna mais curta, para não sobrar buraco. */
    private fun cards(items: List<ClipboardStore.Item>) {
        val ctx = context
        val row = LinearLayout(ctx).apply { orientation = HORIZONTAL }
        val columns = List(cols) { LinearLayout(ctx).apply { orientation = VERTICAL } }
        for (c in columns) row.addView(c, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val fill = IntArray(cols)
        for (item in items) {
            val i = fill.indices.minByOrNull { fill[it] }!!
            fill[i] += if (item.isImage) 7 else 3 + (item.text.length / 22 + item.text.count { it == '\n' }).coerceAtMost(3)
            columns[i].addView(card(item), LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.setMargins(ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f)) })
        }
        list.addView(row)
    }

    private fun card(item: ClipboardStore.Item): View {
        val ctx = context
        val box = LinearLayout(ctx).apply {
            orientation = VERTICAL
            setPressable(theme.card, theme.cardPressed, ctx.dp(12f))
            setOnClickListener {
                if (item.isImage) host.sendImage(Uri.fromFile(store.fileOf(item)), item.mime) else host.commit(item.text)
                host.closePanel()
            }
        }
        if (item.isImage) box.addView(thumb(Uri.fromFile(store.fileOf(item))), LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dpi(96f)).also { it.setMargins(ctx.dpi(6f), ctx.dpi(6f), ctx.dpi(6f), 0) })
        else box.addView(TextView(ctx).apply {
            text = item.text.take(400); setTextColor(if (item.isLink) theme.accent else theme.text); textSize = 14f; maxLines = 4; ellipsize = TextUtils.TruncateAt.END
            setPadding(ctx.dpi(12f), ctx.dpi(10f), ctx.dpi(10f), 0)
        })
        val foot = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        foot.addView(TextView(ctx).apply { text = timeOf(item.time); setTextColor(theme.hint); textSize = 11f; setPadding(ctx.dpi(12f), 0, 0, 0) }, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val pin = IconButton(ctx, if (item.pinned) Icons.PIN_ON else Icons.PIN, if (item.pinned) theme.accent else theme.hint, 16f)
        pin.contentDescription = if (item.pinned) "Desafixar" else "Fixar"
        pin.setOnClickListener { store.togglePin(item); rebuild() }
        foot.addView(pin, LayoutParams(ctx.dpi(38f), ctx.dpi(36f)))
        val del = IconButton(ctx, Icons.TRASH, theme.hint, 16f)
        del.contentDescription = "Apagar"
        del.setOnClickListener { store.remove(item); rebuild() }
        foot.addView(del, LayoutParams(ctx.dpi(38f), ctx.dpi(36f)))
        box.addView(foot)
        return box
    }

    private fun timeOf(t: Long): String {
        val min = (System.currentTimeMillis() - t) / 60000
        return when {
            min < 1 -> "agora"
            min < 60 -> "há $min min"
            t >= startOfDay(1) -> timeFmt.format(java.util.Date(t))
            else -> dayFmt.format(java.util.Date(t))
        }
    }

    private fun thumb(uri: Uri) = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = roundBg(theme.fn, context.dp(10f)); clipToOutline = true
        Thumbs.into(this, uri, context.dpi(140f))
    }

    // ---- capturas de tela

    private fun shotView(s: Screenshots.Shot): View = thumb(s.uri).apply {
        contentDescription = "Captura de tela, ${timeOf(s.time)}"
        setOnClickListener { host.sendImage(s.uri, s.mime); host.closePanel() }
    }

    private fun shotStrip() {
        val ctx = context
        val acc = Screenshots.access(ctx)
        if (acc == Screenshots.Access.NONE || (acc == Screenshots.Access.PARTIAL && shots.isEmpty())) {
            val row = LinearLayout(ctx).apply {
                orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPressable(theme.card, theme.cardPressed, ctx.dp(12f)); setPadding(ctx.dpi(8f), ctx.dpi(8f), ctx.dpi(12f), ctx.dpi(8f))
                setOnClickListener { host.askPhotoAccess() }
            }
            row.addView(IconButton(ctx, Icons.IMAGE, theme.accent), LayoutParams(ctx.dpi(36f), ctx.dpi(32f)))
            row.addView(TextView(ctx).apply { text = if (acc == Screenshots.Access.NONE) "Mostrar capturas de tela aqui" else "Só posso ver algumas fotos. Libere todas para as capturas aparecerem"; setTextColor(theme.text); textSize = 14f }, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(ctx).apply { text = "Permitir"; setTextColor(theme.accent); textSize = 14f; typeface = Typeface.DEFAULT_BOLD })
            list.addView(row, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.setMargins(ctx.dpi(3f), ctx.dpi(5f), ctx.dpi(3f), ctx.dpi(2f)) })
            return
        }
        if (shots.isEmpty()) return
        title("Capturas recentes")
        val strip = LinearLayout(ctx).apply { orientation = HORIZONTAL }
        for (s in shots.take(10)) strip.addView(shotView(s), LayoutParams(ctx.dpi(66f), ctx.dpi(92f)).also { it.setMargins(ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f)) })
        list.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(strip) })
    }

    private fun showShots() {
        val ctx = context
        when (Screenshots.access(ctx)) {
            Screenshots.Access.NONE -> { note("Para mostrar suas capturas de tela, o teclado precisa ver as fotos do aparelho. Nada sai do celular.", "Permitir") { host.askPhotoAccess() }; return }
            Screenshots.Access.PARTIAL -> note("Só aparecem as fotos que você escolheu. Para as novas entrarem sozinhas, permita todas.", "Permitir todas") { host.askPhotoAccess() }
            else -> { }
        }
        val items = shots.ifEmpty { found.recent }
        if (found.loading) { note("Procurando…"); return }
        if (shots.isEmpty()) note(when {
            found.error != null -> "O Android não deixou ler as fotos (${found.error})."
            found.seen == 0 -> "O Android não me mostrou nenhuma foto deste aparelho."
            else -> "Não achei capturas entre as ${found.seen} imagens mais novas. Estas são as últimas da galeria:"
        })
        val n = if (landscape) 8 else 4
        for (chunk in items.chunked(n)) {
            val row = LinearLayout(ctx).apply { orientation = HORIZONTAL }
            for (s in chunk) row.addView(shotView(s), LayoutParams(0, ctx.dpi(124f), 1f).also { it.setMargins(ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f)) })
            repeat(n - chunk.size) { row.addView(View(ctx), LayoutParams(0, 1, 1f).also { it.setMargins(ctx.dpi(3f), 0, ctx.dpi(3f), 0) }) }
            list.addView(row)
        }
    }

    private fun note(s: String, action: String? = null, onClick: () -> Unit = {}) {
        val ctx = context
        list.addView(TextView(ctx).apply {
            text = s; setTextColor(theme.hint); textSize = 14f; gravity = Gravity.CENTER
            setPadding(ctx.dpi(20f), ctx.dpi(20f), ctx.dpi(20f), ctx.dpi(10f))
        })
        if (action != null) list.addView(makeChip(ctx, theme, action, true).apply { setOnClickListener { onClick() } },
            LayoutParams(ctx.dpi(170f), ctx.dpi(40f)).also { it.gravity = Gravity.CENTER_HORIZONTAL; it.bottomMargin = ctx.dpi(8f) })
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

// ====================================================================== Ajustes rápidos

/** Barra fina entre as ferramentas e as teclas: arraste e veja o teclado mudar na hora. Deitado, também ajusta a margem. */
class HeightStrip(
    ctx: Context, private val theme: KbTheme, height: Int, onHeight: (Int) -> Unit,
    margin: Int?, onMargin: (Int) -> Unit, onDone: () -> Unit,
) : LinearLayout(ctx) {
    private val h = ctx.dpi(36f)

    init {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(ctx.dpi(8f), 0, ctx.dpi(8f), 0)
        setBackgroundColor(theme.panelBg)
        val bars = ArrayList<Pair<SeekBar, Int>>()
        bars += bar(if (margin != null) "↕" else "", "Altura do teclado", Prefs.HEIGHT_MIN, Prefs.HEIGHT_MAX, height, onHeight) to 100 - Prefs.HEIGHT_MIN
        if (margin != null) bars += bar("↔", "Margem dos lados", 0, Prefs.MARGIN_MAX, margin, onMargin) to 11
        addView(makeChip(ctx, theme, "Padrão").apply { setOnClickListener { for ((b, d) in bars) b.progress = d } }, LayoutParams(ctx.dpi(70f), h).also { it.marginStart = ctx.dpi(4f) })
        addView(makeChip(ctx, theme, "Pronto", true).apply { setOnClickListener { onDone() } }, LayoutParams(ctx.dpi(70f), h).also { it.marginStart = ctx.dpi(6f) })
    }

    private fun bar(mark: String, name: String, min: Int, max: Int, value: Int, onChange: (Int) -> Unit): SeekBar {
        val v0 = value.coerceIn(min, max)
        val label = TextView(context).apply { setTextColor(theme.text); textSize = 14f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; maxLines = 1; text = "$mark $v0%".trim() }
        val tint = android.content.res.ColorStateList.valueOf(theme.accent)
        val b = SeekBar(context).apply {
            progressTintList = tint; thumbTintList = tint
            this.max = max - min; progress = v0 - min; contentDescription = name
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { label.text = "$mark ${p + min}%".trim(); onChange(p + min) }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        addView(label, LayoutParams(context.dpi(if (mark.isEmpty()) 50f else 64f), h))
        addView(b, LayoutParams(0, h, 1f))
        return b
    }
}

/** O que mais se mexe, sem sair da conversa. O resto fica no app. */
class QuickPanel(ctx: Context, theme: KbTheme, host: PanelHost, private val prefs: Prefs) : Panel(ctx, theme, host, "Ajustes rápidos") {
    private val col = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(ctx.dpi(5f), 0, ctx.dpi(5f), ctx.dpi(8f)) }

    init {
        headerExtra.addView(IconButton(ctx, Icons.SETTINGS, theme.text).apply {
            contentDescription = "Todos os ajustes"; setPressable(theme.card, theme.cardPressed, ctx.dp(10f)); setOnClickListener { host.openSettings() }
        }, LayoutParams(ctx.dpi(52f), ViewGroup.LayoutParams.MATCH_PARENT).also { it.setMargins(0, ctx.dpi(4f), 0, ctx.dpi(4f)) })
        body.addView(ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(col) }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    override fun onShow() {
        val ctx = context
        col.removeAllViews()
        val land = KbTheme.isLandscape(ctx)
        val themes = LinearLayout(ctx).apply { orientation = HORIZONTAL }
        val ids = listOf(Themes.SYSTEM, Themes.LIGHT, Themes.DARK) + (if (prefs.photoTs != 0L) listOf(Themes.PHOTO) else emptyList()) + Themes.colors.map { it.id }
        for (id in ids) themes.addView(ThemeSwatch(ctx, KbTheme.resolve(ctx, prefs, id), Themes.nameOf(id).removePrefix("Igual ao ").replaceFirstChar { it.uppercase() }, prefs.theme == id, theme.text, theme.accent).apply {
            setOnClickListener { prefs.theme = id }
        }, if (land) LayoutParams(0, ctx.dpi(64f), 1f) else LayoutParams(ctx.dpi(74f), ctx.dpi(72f)))
        // deitado cabem todos, repartindo a largura; em pé a fileira rola
        if (land) col.addView(themes, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        else col.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(themes) })

        // só ícones: aceso = ligado. Segurar mostra o nome.
        val tiles = ArrayList<View>()
        fun tile(icon: Int, name: String, on: () -> Boolean, tap: () -> Unit) {
            val v = IconButton(ctx, icon, theme.text, 22f)
            fun paint() {
                v.tint = if (on()) theme.onAccent else theme.text
                v.setPressable(if (on()) theme.accent else theme.card, theme.cardPressed, ctx.dp(14f))
                v.contentDescription = name
                v.invalidate()
            }
            paint()
            v.setOnClickListener { tap(); paint() }
            v.setOnLongClickListener { android.widget.Toast.makeText(ctx, name, android.widget.Toast.LENGTH_SHORT).show(); true }
            tiles += v
        }
        fun toggle(icon: Int, name: String, get: () -> Boolean, set: (Boolean) -> Unit) = tile(icon, name, get) { set(!get()) }
        toggle(Icons.VIBRATE, "Vibração", { prefs.haptic }) { prefs.haptic = it }
        toggle(Icons.SOUND, "Som das teclas", { prefs.keySound }) { prefs.keySound = it }
        toggle(Icons.BALLOON, "Balão da letra", { prefs.keyPreview }) { prefs.keyPreview = it }
        toggle(Icons.SWIPE, "Deslizar para escrever", { prefs.gestureTyping }) { prefs.gestureTyping = it }
        toggle(Icons.SPELL, "Corretor", { prefs.autocorrect }) { prefs.autocorrect = it }
        toggle(Icons.SUGGEST, "Sugestões", { prefs.suggestions }) { prefs.suggestions = it }
        if (land) toggle(Icons.NUMBERS, "Linha de números (deitado)", { prefs.numberRowLand }) { prefs.numberRowLand = it }
        else toggle(Icons.NUMBERS, "Linha de números", { prefs.numberRow }) { prefs.numberRow = it }
        toggle(Icons.GLOBE, "Botão de idioma", { prefs.showGlobe }) { prefs.showGlobe = it }
        tile(Icons.HEIGHT, "Tamanho do teclado", { false }) { host.openHeight() }
        tile(Icons.PALETTE, "Temas", { false }) { host.openSettings("theme") }
        val n = if (land) 10 else 5
        for (chunk in tiles.chunked(n)) {
            val row = LinearLayout(ctx).apply { orientation = HORIZONTAL }
            for (t in chunk) row.addView(t, LayoutParams(0, ctx.dpi(48f), 1f).also { it.setMargins(ctx.dpi(4f), ctx.dpi(4f), ctx.dpi(4f), ctx.dpi(4f)) })
            col.addView(row)
        }
    }
}

/** Miniatura de um tema: um tecladinho desenhado com as cores (ou a foto) dele. */
class ThemeSwatch(ctx: Context, private val t: KbTheme, private val name: String, private val selected: Boolean, private val ink: Int, private val ring: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = android.graphics.RectF()
    private val clip = android.graphics.Path()
    private val back = t.backdrop()

    init { contentDescription = name; isClickable = true }

    override fun onDraw(c: Canvas) {
        val m = context.dp(5f)
        val textH = context.dp(18f)
        r.set(m, m, width - m, height - textH)
        clip.reset(); clip.addRoundRect(r, context.dp(10f), context.dp(10f), android.graphics.Path.Direction.CW)
        c.save(); c.clipPath(clip)
        back.setBounds(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt()); back.draw(c)
        val g = context.dp(3f); val n = 5; val rows = 3
        val kw = (r.width() - g * (n + 1)) / n; val kh = (r.height() - g * (rows + 1)) / rows
        p.style = Paint.Style.FILL
        for (y in 0 until rows) for (x in 0 until n) {
            p.color = if (y == rows - 1 && x == n - 1) t.accent else if (y == rows - 1 && x == 0) t.fn else t.key
            val l = r.left + g + x * (kw + g); val tp = r.top + g + y * (kh + g)
            c.drawRoundRect(l, tp, l + kw, tp + kh, context.dp(2.5f), context.dp(2.5f), p)
        }
        c.restore()
        p.style = Paint.Style.STROKE
        p.strokeWidth = context.dp(if (selected) 2.5f else 1f)
        p.color = if (selected) ring else withAlpha(ink, 0x40)
        c.drawRoundRect(r, context.dp(10f), context.dp(10f), p)
        p.style = Paint.Style.FILL
        p.color = if (selected) ring else ink; p.textAlign = Paint.Align.CENTER; p.textSize = context.dp(11f)
        c.drawText(name, width / 2f, height - context.dp(5f), p)
    }
}

// ====================================================================== Emojis

/** Lista completa (Unicode 17) em assets/emojis.txt; só aparecem os que o aparelho sabe desenhar. */
object EmojiData {
    class Emoji(val s: String, val tones: Boolean)

    private val tabs = mapOf(
        "smileys_emotion" to "😀", "people_body" to "👍", "animals_nature" to "🐶", "food_drink" to "🍕", "travel_places" to "🚗",
        "activities" to "⚽", "objects" to "💡", "symbols" to "❤️", "flags" to "🏁",
    )
    /** aba 0 = recentes */
    val icons: List<String> = listOf("🕘") + tabs.values
    private var cache: List<List<Emoji>>? = null

    /** Fora da thread principal (confere o suporte de quase 2 mil emojis). */
    @Synchronized fun load(ctx: Context): List<List<Emoji>> {
        cache?.let { return it }
        val paint = Paint()
        val byGroup = HashMap<String, List<Emoji>>()
        try {
            var group = ""
            ctx.assets.open("emojis.txt").bufferedReader().forEachLine { line ->
                if (line.startsWith("#") && line.length < 40 && !line.contains(' ')) group = line.substring(1)
                else byGroup[group] = line.split(' ').filter { it.isNotEmpty() }
                    .map { Emoji(it.removeSuffix("~"), it.endsWith("~")) }.filter { paint.hasGlyph(it.s) }
            }
        } catch (_: Exception) { }
        return tabs.keys.map { byGroup[it] ?: emptyList() }.also { if (byGroup.isNotEmpty()) cache = it }
    }

    private val toneChars = listOf("🏻", "🏼", "🏽", "🏾", "🏿")

    /** O emoji nos tons de pele (vazio se não tiver). O tom entra logo depois do primeiro símbolo. */
    fun tones(e: Emoji): List<String> {
        if (!e.tones) return emptyList()
        val n = Character.charCount(e.s.codePointAt(0))
        val rest = e.s.substring(n).removePrefix("\uFE0F")
        val paint = Paint()
        val out = toneChars.map { e.s.substring(0, n) + it + rest }
        return if (out.all { paint.hasGlyph(it) }) listOf(e.s) + out else emptyList()
    }
}

class EmojiPanel(ctx: Context, theme: KbTheme, host: PanelHost, private val prefs: Prefs) : Panel(ctx, theme, host, "Emojis") {

    private var groups: List<List<EmojiData.Emoji>> = emptyList()
    private var shown: List<EmojiData.Emoji> = emptyList()
    private val tabs = LinearLayout(ctx).apply { orientation = HORIZONTAL }
    private val empty = TextView(ctx).apply {
        text = "Os emojis que você usar aparecem aqui."; setTextColor(theme.hint); textSize = 14f; gravity = Gravity.CENTER
    }
    private var tonePopup: PopupWindow? = null

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup?): View {
            val v = old as? TextView ?: TextView(ctx).apply {
                textSize = 25f; gravity = Gravity.CENTER; includeFontPadding = false
                layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dpi(46f))
            }
            v.text = shown[i].s
            return v
        }
    }
    private val grid = GridView(ctx).apply {
        numColumns = if (ctx.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) 14 else 8
        isVerticalScrollBarEnabled = false
        selector = roundBg(theme.keyPressed, ctx.dp(10f))
        setPadding(ctx.dpi(4f), 0, ctx.dpi(4f), ctx.dpi(4f)); clipToPadding = false
    }

    init {
        val del = makeChip(ctx, theme, "⌫").apply { textSize = 18f; setRepeatAction { host.sendKey(KeyEvent.KEYCODE_DEL) } }
        headerExtra.addView(del, LayoutParams(ctx.dpi(56f), ViewGroup.LayoutParams.MATCH_PARENT).also { it.setMargins(0, ctx.dpi(4f), 0, ctx.dpi(4f)) })
        val col = LinearLayout(ctx).apply { orientation = VERTICAL }
        val area = FrameLayout(ctx)
        area.addView(grid, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        area.addView(empty, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        col.addView(area, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        col.addView(tabs, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dpi(40f)))
        body.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        for ((i, icon) in EmojiData.icons.withIndex())
            tabs.addView(TextView(ctx).apply { text = icon; textSize = 17f; gravity = Gravity.CENTER; setOnClickListener { select(i) } },
                LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        grid.adapter = adapter
        grid.setOnItemClickListener { _, _, i, _ -> shown.getOrNull(i)?.let { use(it.s) } }
        grid.setOnItemLongClickListener { _, v, i, _ -> showTones(v, shown[i]) }
    }

    private fun recents() = prefs.recentEmoji.split(" ").filter { it.isNotEmpty() }

    private fun use(e: String) {
        host.commit(e)
        prefs.recentEmoji = (listOf(e) + recents().filter { it != e }).take(40).joinToString(" ")
    }

    override fun onShow() {
        val first = if (recents().isNotEmpty()) 0 else 1
        select(first)
        if (groups.isEmpty()) Thread {
            val g = EmojiData.load(context.applicationContext)
            uiHandler.post { groups = g; if (current != 0) select(current) }
        }.start()
    }

    override fun onHide() { try { tonePopup?.dismiss() } catch (_: Exception) { } }

    private var current = 1

    private fun select(i: Int) {
        current = i
        for (k in 0 until tabs.childCount) tabs.getChildAt(k).background = if (k == i) roundBg(withAlpha(theme.accent, 0x33), context.dp(10f)) else null
        shown = if (i == 0) recents().map { EmojiData.Emoji(it, false) } else groups.getOrNull(i - 1) ?: emptyList()
        empty.visibility = if (i == 0 && shown.isEmpty()) VISIBLE else GONE
        adapter.notifyDataSetChanged()
        grid.setSelection(0)
    }

    private fun showTones(anchor: View, e: EmojiData.Emoji): Boolean {
        val list = EmojiData.tones(e)
        if (list.isEmpty()) return false
        val ctx = context
        val cell = ctx.dpi(46f); val pad = ctx.dpi(4f)
        val row = LinearLayout(ctx).apply { orientation = HORIZONTAL; setPadding(pad, pad, pad, pad); background = roundBg(theme.balloon, ctx.dp(14f)) }
        val pop = PopupWindow(row, cell * list.size + 2 * pad, cell + 2 * pad, false).apply {
            isOutsideTouchable = true
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            elevation = ctx.dp(6f)
        }
        for (s in list) row.addView(TextView(ctx).apply {
            text = s; textSize = 25f; gravity = Gravity.CENTER; includeFontPadding = false
            setOnClickListener { use(s); try { pop.dismiss() } catch (_: Exception) { } }
        }, LayoutParams(cell, cell))
        try { tonePopup?.dismiss(); pop.showAsDropDown(anchor, (anchor.width - pop.width) / 2, -anchor.height - pop.height); tonePopup = pop } catch (_: Exception) { return false }
        return true
    }
}

/** Desenha o teclado no tamanho real de [virtualWidth] e encolhe tudo para caber: a prévia fica igual ao de verdade. */
class ScaledBox(ctx: Context, private val virtualWidth: Int) : ViewGroup(ctx) {
    private var k = 1f
    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        k = width / virtualWidth.toFloat()
        val c = getChildAt(0)
        c.measure(MeasureSpec.makeMeasureSpec(virtualWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(width, (c.measuredHeight * k).toInt())
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val c = getChildAt(0)
        c.pivotX = 0f; c.pivotY = 0f; c.scaleX = k; c.scaleY = k
        c.layout(0, 0, c.measuredWidth, c.measuredHeight)
    }
}
