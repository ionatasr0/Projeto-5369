package com.joojdevs.keys

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * App de ajustes: uma tela inicial com categorias e uma página para cada uma.
 * Feito só com Views, sem dependências extras. As mudanças valem na hora no teclado.
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var root: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private var page = ""
    /** Prévia do teclado fixa no topo das páginas de tema e tamanho */
    private var preview: FrameLayout? = null
    private val main = Handler(Looper.getMainLooper())

    private var night = false
    private val bg get() = if (night) 0xFF0F1115.toInt() else 0xFFF1F2F6.toInt()
    private val card get() = if (night) 0xFF1B1E24.toInt() else 0xFFFFFFFF.toInt()
    private val cardPressed get() = if (night) 0xFF292D35.toInt() else 0xFFE3E6ED.toInt()
    private val ink get() = if (night) 0xFFF0F1F4.toInt() else 0xFF1A1C20.toInt()
    private val muted get() = if (night) 0xFF9DA3AF.toInt() else 0xFF5F6672.toInt()
    private val brand get() = if (night) 0xFF7FA6FF.toInt() else 0xFF2F6BEB.toInt()
    private val line get() = withAlpha(ink, 0x1A)

    private class Page(val id: String, val title: String, val sub: String, val icon: Int, val build: () -> Unit)
    private val pages by lazy {
        listOf(
            Page("theme", "Temas", "Cores, sua foto, cor de destaque", Icons.PALETTE) { themePage() },
            Page("size", "Tamanho e teclas", "Altura, balão, linha de números", Icons.HEIGHT) { sizePage() },
            Page("feel", "Som e vibração", "Clique das teclas e intensidade", Icons.SOUND) { feelPage() },
            Page("typing", "Digitação", "Corretor, sugestões, deslizar", Icons.KEYBOARD) { typingPage() },
            Page("bar", "Botões da barra", "Escolha o que aparece em cima das teclas", Icons.TOOLS) { barPage() },
            Page("clip", "Área de transferência", "Histórico e capturas de tela", Icons.CLIPBOARD) { clipPage() },
            Page("privacy", "Privacidade", "O que fica guardado e como apagar", Icons.LOCK) { privacyPage() },
            Page("about", "Sobre", "Versão, tradução e créditos", Icons.INFO) { aboutPage() },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        night = KbTheme.isNight(this)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        if (Build.VERSION.SDK_INT >= 30) {
            val m = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.decorView.post { window.insetsController?.setSystemBarsAppearance(if (night) 0 else m, m) }
        } else @Suppress("DEPRECATION") { if (!night) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR }
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        setContentView(root)
        open(savedInstanceState?.getString("page") ?: intent.getStringExtra("page") ?: "")
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); open(intent.getStringExtra("page") ?: "") }
    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putString("page", page) }

    /** Voltou das configurações do sistema ou da permissão: atualiza o que está na tela. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && (page == "" || page == "clip") && status() != shownStatus) open(page)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (page != "") open("") else @Suppress("DEPRECATION") super.onBackPressed() }

    // ------------------------------------------------------------------ navegação

    private var shownStatus = ""
    private fun status() = "${isEnabled()}|${isSelected()}|${Screenshots.access(this)}"

    private fun open(id: String, keepScroll: Boolean = false) {
        val y = if (keepScroll) scroll.scrollY else 0
        val p = pages.firstOrNull { it.id == id }
        page = p?.id ?: ""
        shownStatus = status()
        preview = null
        root.removeAllViews()
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), 0, dpi(16f), dpi(32f)) }
        scroll = ScrollView(this).apply { addView(content) }
        if (p != null) root.addView(header(p.title))
        if (p == null) homePage() else p.build()
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        if (keepScroll) scroll.post { scroll.scrollTo(0, y) }
    }

    private fun header(title: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dpi(6f), dpi(8f), dpi(16f), dpi(4f))
        addView(IconButton(this@SettingsActivity, Icons.BACK, ink, 18f).apply {
            contentDescription = "Voltar"; setPressable(0, cardPressed, dp(24f)); setOnClickListener { open("") }
        }, LinearLayout.LayoutParams(dpi(48f), dpi(48f)))
        addView(text(title, 22f, ink, true).apply { setPadding(dpi(6f), 0, 0, 0) })
    }

    // ------------------------------------------------------------------ páginas

    private fun homePage() {
        content.addView(text("JoojKeys", 32f, ink, true).pad(top = 28f, bottom = 14f))
        val en = isEnabled(); val sel = isSelected()
        if (!en || !sel) {
            val g = group()
            g.addView(text(if (!en) "Falta ativar o teclado" else "Falta escolher o teclado", 17f, ink, true).apply { setPadding(dpi(16f), dpi(14f), dpi(16f), dpi(2f)) })
            g.addView(text(if (!en) "Ligue o JoojKeys na lista de teclados do Android. O aviso que aparece é padrão para qualquer teclado."
                else "Ele já está ativado. Agora escolha o JoojKeys como teclado em uso.", 14f, muted).apply { setPadding(dpi(16f), 0, dpi(16f), dpi(10f)) })
            g.addView(button(if (!en) "Ativar o JoojKeys" else "Escolher o JoojKeys") {
                if (!en) startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                else (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            }, lp(bottom = 14f).also { it.marginStart = dpi(16f); it.marginEnd = dpi(16f) })
        }
        content.addView(EditText(this).apply {
            hint = "Toque aqui para testar o teclado"
            setTextColor(ink); setHintTextColor(muted); textSize = 16f
            setPadding(dpi(16f), dpi(14f), dpi(16f), dpi(14f))
            background = roundBg(card, dp(16f))
        }, lp(top = 4f, bottom = 14f))
        val g = group()
        for ((i, p) in pages.withIndex()) {
            if (i > 0) g.addView(divider(68f))
            val row = row { open(p.id) }
            row.addView(IconButton(this, p.icon, brand).apply { background = roundBg(withAlpha(brand, 0x1F), dp(20f)) }, LinearLayout.LayoutParams(dpi(40f), dpi(40f)).also { it.marginEnd = dpi(12f) })
            row.addView(labels(p.title, p.sub), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            g.addView(row)
        }
    }

    private fun themePage() {
        addPreview()
        title("Cores")
        val ids = listOf(Themes.SYSTEM, Themes.LIGHT, Themes.DARK) + Themes.colors.map { it.id }
        val cols = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) 8 else 4
        val g = group().apply { setPadding(dpi(8f), dpi(10f), dpi(8f), dpi(8f)) }
        for (chunk in ids.chunked(cols)) {
            val r = LinearLayout(this)
            for (id in chunk) r.addView(ThemeSwatch(this, KbTheme.resolve(this, prefs, id), if (id == Themes.SYSTEM) "Sistema" else Themes.nameOf(id), prefs.theme == id, ink, brand).apply {
                setOnClickListener { prefs.theme = id; open("theme", true) }
            }, LinearLayout.LayoutParams(0, dpi(78f), 1f))
            repeat(cols - chunk.size) { r.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            g.addView(r)
        }

        title("Sua foto")
        val ph = group()
        val using = prefs.theme == Themes.PHOTO && prefs.photoTs != 0L
        if (prefs.photoTs != 0L && !using) { ph.addView(action("Usar minha foto", "Volta para a última que você escolheu") { prefs.theme = Themes.PHOTO; open("theme", true) }); ph.addView(divider()) }
        ph.addView(action(if (prefs.photoTs == 0L) "Escolher uma foto" else "Trocar a foto", if (prefs.photoTs == 0L) "Vira o fundo do teclado" else null) { pickPhoto() })
        val where = { it: Int -> if (it < 34) "topo" else if (it > 66) "base" else "meio" }
        if (using) {
            ph.addView(divider()); ph.addView(slider("Posição da foto, em pé", 0, 100, prefs.photoPos, where) { prefs.photoPos = it; refreshPreview(false) })
            ph.addView(divider()); ph.addView(slider("Posição da foto, deitado", 0, 100, prefs.photoPosLand, where) { prefs.photoPosLand = it; refreshPreview(true) })
            ph.addView(divider()); ph.addView(slider(if (prefs.photoDark) "Escurecer a foto" else "Clarear a foto", 0, 80, prefs.photoDim) { prefs.photoDim = it; refreshPreview() })
            ph.addView(divider()); ph.addView(slider("Opacidade das teclas", 0, 100, prefs.photoKeys) { prefs.photoKeys = it; refreshPreview() })
            ph.addView(divider()); ph.addView(switch("Teclas escuras", "Desligue se a foto for bem clara", prefs.photoDark) { prefs.photoDark = it; open("theme", true) })
        }

        title("Cor de destaque")
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val dots = LinearLayout(this).apply { setPadding(dpi(10f), dpi(12f), dpi(10f), dpi(12f)) }
        for (c in Themes.accents) {
            val on = prefs.accent == c
            dots.addView(TextView(this).apply {
                gravity = Gravity.CENTER; textSize = if (c == 0) 12f else 18f; typeface = Typeface.DEFAULT_BOLD
                text = if (c == 0) "Auto" else if (on) "✓" else ""
                setTextColor(if (c == 0) ink else Color.WHITE)
                contentDescription = if (c == 0) "Cor do tema" else "Cor de destaque ${Themes.accents.indexOf(c)}"
                background = roundBg(if (c == 0) cardPressed else c, dp(22f)).apply { if (on) setStroke(dpi(3f), ink) }
                setOnClickListener { prefs.accent = c; open("theme", true) }
            }, LinearLayout.LayoutParams(dpi(44f), dpi(44f)).also { it.setMargins(dpi(5f), 0, dpi(5f), 0) })
        }
        hs.addView(dots); group().addView(hs)
    }

    private fun sizePage() {
        addPreview()
        title("Altura do teclado")
        val h = group()
        h.addView(slider("Em pé", Prefs.HEIGHT_MIN, Prefs.HEIGHT_MAX, prefs.heightPct) { prefs.heightPct = it; refreshPreview(false) })
        h.addView(divider())
        h.addView(slider("Deitado", Prefs.HEIGHT_MIN, Prefs.HEIGHT_MAX, prefs.heightPctLand) { prefs.heightPctLand = it; refreshPreview(true) })
        h.addView(divider())
        h.addView(slider("Margem dos lados, deitado", 0, Prefs.MARGIN_MAX, prefs.marginLand, { if (it == 0) "sem margem" else "$it%" }) { prefs.marginLand = it; refreshPreview(true) })
        hint("Também dá para mudar direto no teclado: toque nos quadradinhos e depois na seta ↕.")
        title("Balão da letra")
        val b = group()
        b.addView(switch("Mostrar balão ao tocar", null, prefs.keyPreview) { prefs.keyPreview = it })
        b.addView(divider())
        b.addView(slider("Tamanho do balão", 80, 140, prefs.balloonPct) { prefs.balloonPct = it })
        title("Teclas")
        val k = group()
        k.addView(switch("Linha de números, em pé", "1 2 3… sempre em cima", prefs.numberRow) { prefs.numberRow = it; refreshPreview(false) })
        k.addView(divider())
        k.addView(switch("Linha de números, deitado", null, prefs.numberRowLand) { prefs.numberRowLand = it; refreshPreview(true) })
        k.addView(divider())
        k.addView(switch("Botão de idioma (globo)", "Desligado: segure o espaço para trocar", prefs.showGlobe) { prefs.showGlobe = it; refreshPreview() })
    }

    private var feedback: Feedback? = null
    private fun feedback() = (feedback ?: Feedback(this).also { feedback = it }).also { it.load(prefs) }

    override fun onDestroy() { feedback?.release(); feedback = null; super.onDestroy() }

    private fun feelPage() {
        val f = feedback()
        title("Vibração")
        val v = group()
        v.addView(switch("Vibrar ao digitar", if (f.canVibrate) null else "Este aparelho não tem motor de vibração", prefs.haptic) { prefs.haptic = it; if (it) feedback().tick() })
        v.addView(divider())
        v.addView(slider("Intensidade", 1, 100, prefs.hapticPct, onStop = { feedback().tick() }) { prefs.hapticPct = it })
        title("Som")
        val s = group()
        s.addView(switch("Clique ao digitar", "Fica mudo se o celular estiver no silencioso ou só vibrando", prefs.keySound) { prefs.keySound = it; if (it) feedback().click() })
        s.addView(divider())
        s.addView(slider("Volume do clique", 1, 100, prefs.soundPct, onStop = { feedback().click() }) { prefs.soundPct = it })
        hint("Solte a barra para sentir ou ouvir como ficou. O clique também acompanha o volume do sistema do Android.")
    }

    private fun typingPage() {
        title("Corretor e sugestões")
        val a = group()
        a.addView(switch("Corretor automático", "Corrige no espaço. Apagar logo depois desfaz", prefs.autocorrect) { prefs.autocorrect = it }); a.addView(divider())
        a.addView(switch("Sugestões de palavras", "Três sugestões acima das teclas", prefs.suggestions) { prefs.suggestions = it }); a.addView(divider())
        a.addView(switch("Aprender o que eu digito", "Fica só neste aparelho", prefs.learn) { prefs.learn = it }); a.addView(divider())
        a.addView(switch("Maiúscula automática", "No começo das frases", prefs.autoCap) { prefs.autoCap = it }); a.addView(divider())
        a.addView(switch("Dois espaços viram ponto", null, prefs.doubleSpacePeriod) { prefs.doubleSpacePeriod = it })
        title("Gestos")
        val g = group()
        g.addView(switch("Deslizar para escrever", "Passe o dedo pelas letras sem soltar", prefs.gestureTyping) { prefs.gestureTyping = it }); g.addView(divider())
        g.addView(switch("Mover o cursor pelo espaço", "Deslize na barra de espaço", prefs.spaceSwipe) { prefs.spaceSwipe = it })
    }

    private fun barPage() {
        addPreview(true)
        title("Mostrar na barra")
        val g = group()
        val names = mapOf(
            TopBar.TOOL_EMOJI to "Emojis", TopBar.TOOL_TRANSLATE to "Traduzir", TopBar.TOOL_CLIPBOARD to "Área de transferência",
            TopBar.TOOL_EDIT to "Edição de texto", TopBar.TOOL_HEIGHT to "Tamanho do teclado",
        )
        for ((i, e) in names.entries.withIndex()) {
            if (i > 0) g.addView(divider(68f))
            val r = switch(e.value, null, e.key !in prefs.hiddenTools) { on ->
                prefs.hiddenTools = if (on) prefs.hiddenTools - e.key else prefs.hiddenTools + e.key
                refreshPreview()
            } as LinearLayout
            r.addView(IconButton(this, TopBar.iconOf(e.key), ink), 0, LinearLayout.LayoutParams(dpi(36f), dpi(36f)).also { it.marginEnd = dpi(14f) })
            g.addView(r)
        }
        hint("O botão de ajustes rápidos fica sempre na barra, para você conseguir voltar aqui.")
    }

    private fun clipPage() {
        title("Histórico")
        val a = group()
        a.addView(switch("Guardar o que eu copio", "Textos e imagens. Senhas marcadas como sensíveis ficam de fora", prefs.clipboardHistory) { prefs.clipboardHistory = it }); a.addView(divider())
        a.addView(action("Apagar todo o histórico", "Inclusive os itens fixados") {
            confirm("Apagar todo o histórico?", "Os itens fixados também somem. Não dá para desfazer.") {
                prefs.clearClipboardTs = System.currentTimeMillis(); toast("Será apagado assim que o teclado abrir.")
            }
        })
        title("Capturas de tela")
        val b = group()
        b.addView(switch("Mostrar capturas recentes", "Aparecem junto do que você copiou", prefs.screenshots) { prefs.screenshots = it }); b.addView(divider())
        val acc = Screenshots.access(this)
        b.addView(action(
            when (acc) { Screenshots.Access.FULL -> "Acesso às fotos liberado"; Screenshots.Access.PARTIAL -> "Acesso só a algumas fotos"; else -> "Permitir acesso às fotos" },
            when (acc) { Screenshots.Access.FULL -> "O teclado só procura capturas de tela"; Screenshots.Access.PARTIAL -> "Capturas novas não aparecem sozinhas. Toque para permitir todas"; else -> "Necessário para achar as capturas. Nada sai do celular" },
        ) { if (acc != Screenshots.Access.FULL) startActivity(Intent(this, PhotoPermissionActivity::class.java)) })
    }

    private fun privacyPage() {
        hint("O que você digita nunca sai do celular. A internet só é usada para baixar os idiomas da tradução, uma vez cada.")
        val a = group()
        a.addView(switch("Aprender o que eu digito", "Senhas, e-mails e modo anônimo nunca entram", prefs.learn) { prefs.learn = it }); a.addView(divider())
        a.addView(action("Esquecer palavras aprendidas", null) {
            confirm("Esquecer as palavras aprendidas?", "O corretor volta ao dicionário original. Não dá para desfazer.") {
                prefs.clearLearnedTs = System.currentTimeMillis(); toast("Será apagado assim que o teclado abrir.")
            }
        })
        a.addView(divider())
        a.addView(action("Remover a foto do tema", if (prefs.photoTs == 0L) "Nenhuma foto guardada" else null) {
            if (prefs.photoTs != 0L) {
                if (prefs.theme == Themes.PHOTO) prefs.theme = Themes.SYSTEM
                prefs.photoTs = 0L; ThemePhoto.delete(this); open("privacy"); toast("Foto removida.")
            }
        })
    }

    private fun aboutPage() {
        val v = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "" }
        val a = group()
        a.addView(action("JoojKeys $v", "Feito por JoojDevs") {})
        hint("A tradução usa o ML Kit do Google e roda no aparelho. Cada idioma ocupa uns 30 MB.")
        hint("Dicionários: projeto wordfreq (CC BY-SA 4.0). Lista de emojis: Unicode 17.")
    }

    // ------------------------------------------------------------------ foto

    private fun pickPhoto() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
        try { @Suppress("DEPRECATION") startActivityForResult(i, REQ_PHOTO) } catch (_: Exception) { toast("Não achei um app de fotos.") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(req, res, data)
        val uri: Uri = data?.data ?: return
        if (req != REQ_PHOTO || res != RESULT_OK) return
        Thread {
            val ok = ThemePhoto.import(applicationContext, uri)
            main.post {
                if (ok) { prefs.photoTs = System.currentTimeMillis(); prefs.theme = Themes.PHOTO; if (!isDestroyed) open("theme", true) }
                else toast("Não consegui abrir essa imagem.")
            }
        }.start()
    }

    // ------------------------------------------------------------------ prévia

    private var previewTools = false

    private fun addPreview(tools: Boolean = false) {
        previewTools = tools
        val turned = KbTheme.isLandscape(this)
        previewLand = turned
        val f = FrameLayout(this).apply { clipToOutline = true; background = roundBg(card, dp(16f)) }
        preview = f
        root.addView(f, LinearLayout.LayoutParams(if (turned) resources.displayMetrics.widthPixels / 2 else ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .also { it.setMargins(dpi(16f), dpi(4f), dpi(16f), dpi(4f)); it.gravity = Gravity.CENTER_HORIZONTAL })
        refreshPreview()
    }

    private var previewLand = false

    /** [land] = mostrar o teclado como ele fica com o celular deitado (null = continua como está). */
    private fun refreshPreview(land: Boolean? = null) {
        val f = preview ?: return
        if (land != null) previewLand = land
        val lying = previewLand
        val t = KbTheme.resolve(this, prefs, land = lying)
        val dm = resources.displayMetrics
        val width = if (lying) maxOf(dm.widthPixels, dm.heightPixels) else minOf(dm.widthPixels, dm.heightPixels)
        val inset = if (lying) width * prefs.marginLand / 100f else 0f
        Layouts.showGlobe = prefs.showGlobe
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = t.backdrop() }
        box.addView(TopBar(this).apply {
            theme = t; landscape = lying; tools = TopBar.visible(prefs.hiddenTools); toolsMode = previewTools
            sideInset = inset; setSlots(listOf(Slot("ficou"), Slot("lindo", bold = true), Slot("demais")))
        })
        box.addView(KeyboardView(this).apply {
            theme = t; interactive = false; compact = lying; sideInset = inset
            rowHeightPx = dp(if (lying) 34f else 52f) * (if (lying) prefs.heightPctLand else prefs.heightPct) / 100f
            spaceLabel = "Português"
            setLayout(Layouts.build(Layer.LETTERS, if (lying) prefs.numberRowLand else prefs.numberRow, "pt"))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
        f.removeAllViews()
        f.addView(ScaledBox(this, width).apply { addView(box) })
    }

    // ------------------------------------------------------------------ estado do sistema

    private fun isEnabled() = (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).enabledInputMethodList.any { it.packageName == packageName }
    private fun isSelected() = (Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: "").startsWith("$packageName/")

    // ------------------------------------------------------------------ peças de tela

    private fun lp(top: Float = 0f, bottom: Float = 0f) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dpi(top); it.bottomMargin = dpi(bottom) }

    private fun TextView.pad(top: Float = 0f, bottom: Float = 0f): TextView { setPadding(paddingLeft, dpi(top), paddingRight, dpi(bottom)); return this }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun title(s: String) = content.addView(text(s, 14f, muted, true).apply { setPadding(dpi(6f), dpi(18f), 0, dpi(8f)) })
    private fun hint(s: String) = content.addView(text(s, 13f, muted).apply { setPadding(dpi(6f), dpi(10f), dpi(6f), dpi(10f)) })

    private fun group() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = roundBg(card, dp(16f)); clipToOutline = true }
        .also { content.addView(it, lp()) }

    private fun divider(inset: Float = 16f) = View(this).apply {
        setBackgroundColor(line)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).also { it.marginStart = dpi(inset) }
    }

    private fun row(onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dpi(58f)
        setPadding(dpi(16f), dpi(9f), dpi(16f), dpi(9f))
        setPressable(0, cardPressed, 0f)
        setOnClickListener { onClick() }
    }

    private fun labels(title: String, sub: String?) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(text(title, 16f, ink))
        if (sub != null) addView(text(sub, 13f, muted))
    }

    private fun action(title: String, sub: String?, onClick: () -> Unit) = row(onClick).apply {
        addView(labels(title, sub), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun switch(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val sw = Switch(this).apply {
            isChecked = checked; isClickable = false; isFocusable = false; background = null
            val st = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(st, intArrayOf(brand, if (night) 0xFFB8BDC7.toInt() else 0xFFFAFAFA.toInt()))
            trackTintList = ColorStateList(st, intArrayOf(withAlpha(brand, 0x80), withAlpha(ink, 0x50)))
        }
        return row { sw.isChecked = !sw.isChecked; onChange(sw.isChecked) }.apply {
            addView(labels(title, sub), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.marginEnd = dpi(12f) })
            addView(sw)
        }
    }

    private fun slider(title: String, min: Int, max: Int, value: Int, show: (Int) -> String = { "$it%" }, onStop: () -> Unit = {}, onChange: (Int) -> Unit): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(12f), dpi(8f), dpi(8f)) }
        val v0 = value.coerceIn(min, max)
        val now = text(show(v0), 14f, muted).apply { setPadding(0, 0, dpi(8f), 0) }
        val head = LinearLayout(this)
        head.addView(text(title, 16f, ink), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)); head.addView(now)
        box.addView(head)
        box.addView(SeekBar(this).apply {
            this.max = max - min; progress = v0 - min; contentDescription = title
            progressTintList = ColorStateList.valueOf(brand); thumbTintList = ColorStateList.valueOf(brand)
            setPadding(dpi(8f), dpi(10f), dpi(16f), dpi(10f))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { now.text = show(p + min); onChange(p + min) }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) { onStop() }
            })
        })
        return box
    }

    private fun button(label: String, onClick: () -> Unit) = text(label, 16f, if (night) 0xFF10141C.toInt() else Color.WHITE, true).apply {
        gravity = Gravity.CENTER; setPadding(dpi(16f), dpi(13f), dpi(16f), dpi(13f))
        setPressable(brand, withAlpha(brand, 0xC0), dp(14f)); setOnClickListener { onClick() }
    }

    private fun confirm(title: String, msg: String, yes: () -> Unit) {
        val style = if (night) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        AlertDialog.Builder(this, style).setTitle(title).setMessage(msg).setPositiveButton("Apagar") { _, _ -> yes() }.setNegativeButton("Cancelar", null).show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private companion object { const val REQ_PHOTO = 7 }
}
