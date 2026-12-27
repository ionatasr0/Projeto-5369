package com.joojdevs.keys

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.view.inputmethod.InputMethodManager
import android.inputmethodservice.InputMethodService
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File

/** O teclado em si: recebe as teclas, aplica corretor/sugestões e conversa com o app que está digitando. */
class JoojKeysService : InputMethodService(), KeyboardView.Listener, TopBar.Listener, PanelHost {

    private class Correction(val original: String, val corrected: String, val sep: String)

    private lateinit var prefs: Prefs
    private lateinit var predictor: Predictor
    private lateinit var feedback: Feedback
    private lateinit var clipStore: ClipboardStore
    private var clipManager: ClipboardManager? = null
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        val cm = clipManager
        if (cm != null && prefs.clipboardHistory) clipStore.captureFrom(cm)
    }

    private var uiTheme = KbTheme(false)
    private var themeSig = ""
    private fun sigNow() = prefs.themeSig(KbTheme.isNight(this), KbTheme.isLandscape(this))
    private var rootView: LinearLayout? = null
    private var heightStrip: HeightStrip? = null
    /** Mudou algo nos ajustes (no app ou no painel rápido): aplica na hora, sem precisar reabrir o teclado. */
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (kb == null) return@OnSharedPreferenceChangeListener
        when (key) {
            in Prefs.THEME_KEYS -> { uiPost.removeCallbacks(rebuildTheme); uiPost.postDelayed(rebuildTheme, 60) }
            "heightPct", "heightPctLand", "marginLand", "hiddenTools", "keyPreview", "balloonPct", "spaceSwipe", "gestureTyping" -> applyPrefsToView()
            "haptic", "hapticPct", "keySound", "soundPct" -> feedback.load(prefs)
            "numberRow", "numberRowLand", "showGlobe" -> { applyLayout(); fitPanel() }
            "autocorrect", "suggestions", "learn" -> { classifyField(currentInputEditorInfo); refreshSuggestions() }
        }
    }
    private val uiPost = Handler(Looper.getMainLooper())
    private val rebuildTheme = Runnable { if (isInputViewShown && sigNow() != themeSig) reloadTheme() }
    private var kb: KeyboardView? = null
    private var top: TopBar? = null
    private var content: FrameLayout? = null
    private var panel: Panel? = null
    private var panelKind = -1
    private val panels = HashMap<Int, Panel>()

    private var layer = Layer.LETTERS
    private var shift = 0            // 0 off, 1 uma vez, 2 caps lock
    private var lastShiftTap = 0L
    private var lang = "pt"

    private var autocorrectOn = true
    private var suggestOn = true
    private var learnOn = true
    private var smartPunct = true
    private var numericField = false
    private var landscape = false

    private var lastCorrection: Correction? = null
    private var justAutoSpaced = false
    private var lastSpaceTime = 0L
    private var shownSlots: List<Slot?> = emptyList()
    private var gestureField = true
    /** Última palavra feita deslizando (e as alternativas), enquanto ainda dá pra trocar/apagar inteira. */
    private var gestureWord: String? = null
    private var gestureAlts: List<String> = emptyList()
    /** Depois de deslizar, a próxima letra tocada ganha um espaço antes (como no Gboard/Samsung). */
    private var phantomSpace = false
    private var gestureCount = 0

    // ------------------------------------------------------------------ ciclo de vida

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        predictor = Predictor(this)
        feedback = Feedback(this).also { it.load(prefs) }
        clipStore = ClipboardStore(this)
        lang = prefs.language
        predictor.setLanguage(lang)
        clipManager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipManager?.addPrimaryClipChangedListener(clipListener)
        prefs.listen(prefListener)
    }

    override fun onDestroy() {
        clipManager?.removePrimaryClipChangedListener(clipListener)
        prefs.unlisten(prefListener)
        uiPost.removeCallbacks(rebuildTheme)
        feedback.release()
        predictor.save()
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode() = false

    override fun onCreateInputView(): View {
        uiTheme = KbTheme.resolve(this, prefs)
        themeSig = sigNow()
        heightStrip = null
        panels.clear(); panel = null; panelKind = -1
        val t = TopBar(this)
        t.theme = uiTheme
        t.listener = this
        val k = KeyboardView(this)
        k.listener = this
        val frame = FrameLayout(this)
        frame.addView(k, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.background = uiTheme.backdrop()
        rootView = root
        root.addView(t, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        top = t; kb = k; content = frame
        applyPrefsToView()
        applyLayout()
        return root
    }

    private fun applyPrefsToView() {
        val k = kb ?: return
        landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val inset = if (landscape) resources.displayMetrics.widthPixels * prefs.marginLand.coerceIn(0, Prefs.MARGIN_MAX) / 100f else 0f
        k.compact = landscape
        k.sideInset = inset
        top?.landscape = landscape
        top?.tools = TopBar.visible(prefs.hiddenTools)
        top?.sideInset = inset
        k.theme = uiTheme
        k.feedback = feedback
        k.showPreview = prefs.keyPreview
        k.spaceSwipe = prefs.spaceSwipe
        k.gestureTyping = prefs.gestureTyping && gestureField
        k.balloonScale = prefs.balloonPct.coerceIn(80, 140) / 100f
        val pct = if (landscape) prefs.heightPctLand else prefs.heightPct
        k.rowHeightPx = dp(if (landscape) 34f else 52f) * (pct.coerceIn(Prefs.HEIGHT_MIN, Prefs.HEIGHT_MAX) / 100f)
        fitPanel()
    }

    private fun panelHeight(): Int = maxOf(kb?.contentHeight() ?: 0, dp(if (landscape) 170f else 220f).toInt())

    private fun fitPanel() {
        val p = panel ?: return
        val lp = p.layoutParams ?: return
        if (lp.height != panelHeight()) { lp.height = panelHeight(); p.layoutParams = lp }
    }

    /** Remonta a janela com as cores novas e volta para o painel que estava aberto. */
    private fun reloadTheme() {
        val kind = panelKind
        setInputView(onCreateInputView())
        setEnterKey(currentInputEditorInfo)
        styleNavBar()
        refreshSuggestions()
        if (kind >= 0) openPanel(kind)
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (kb == null) return
        closePanel(true)
        panels.clear()            // as colunas dos painéis dependem da orientação
        applyPrefsToView()
        applyLayout()
        uiPost.removeCallbacks(rebuildTheme); uiPost.post(rebuildTheme)    // a foto é recortada de outro jeito
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        if (prefs.clearLearnedTs != prefs.appliedClearLearnedTs) { predictor.clearUser(); prefs.appliedClearLearnedTs = prefs.clearLearnedTs }
        if (prefs.clearClipboardTs != prefs.appliedClearClipboardTs) { clipStore.clearAll(); prefs.appliedClearClipboardTs = prefs.clearClipboardTs }
        lastCorrection = null
        justAutoSpaced = false
        classifyField(attribute)
    }

    private fun classifyField(ei: EditorInfo?) {
        val type = ei?.inputType ?: 0
        val cls = type and InputType.TYPE_MASK_CLASS
        val variation = type and InputType.TYPE_MASK_VARIATION
        val flags = type and InputType.TYPE_MASK_FLAGS
        val password = (cls == InputType.TYPE_CLASS_TEXT && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) ||
            (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        val emailOrUri = cls == InputType.TYPE_CLASS_TEXT && (variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS || variation == InputType.TYPE_TEXT_VARIATION_URI)
        val noSuggestFlag = cls == InputType.TYPE_CLASS_TEXT && (flags and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
        val incognito = ((ei?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        numericField = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME
        val plainText = cls == InputType.TYPE_CLASS_TEXT && !password && !emailOrUri
        autocorrectOn = prefs.autocorrect && plainText && !noSuggestFlag
        suggestOn = prefs.suggestions && plainText && !noSuggestFlag
        learnOn = prefs.learn && plainText && !noSuggestFlag && !incognito
        smartPunct = plainText && !noSuggestFlag
        gestureField = plainText
        gestureWord = null; phantomSpace = false
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (sigNow() != themeSig) setInputView(onCreateInputView())
        lang = prefs.language
        predictor.setLanguage(lang)
        closePanel(true)
        layer = if (numericField) Layer.SYMBOLS else Layer.LETTERS
        shift = 0
        applyPrefsToView()
        applyLayout()
        setEnterKey(info)
        updateAutoShift()
        styleNavBar()
        if (prefs.clipboardHistory) clipManager?.let { clipStore.captureFrom(it) }
        refreshSuggestions()
    }

    private fun styleNavBar() {
        try {
            val w = window?.window ?: return
            w.navigationBarColor = uiTheme.bg
            if (Build.VERSION.SDK_INT >= 30) {
                w.insetsController?.setSystemBarsAppearance(
                    if (uiTheme.dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                )
            }
        } catch (_: Exception) { }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        kb?.cancelTouches()
        kb?.dismissPopups()
        super.onFinishInputView(finishingInput)
    }

    override fun onFinishInput() {
        predictor.save()
        super.onFinishInput()
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candStart: Int, candEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candStart, candEnd)
        refreshSuggestions()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && panel != null) { closePanel(true); return true }
        return super.onKeyDown(keyCode, event)
    }

    // ------------------------------------------------------------------ layout / shift / enter

    private fun applyLayout() {
        val k = kb ?: return
        Layouts.showGlobe = prefs.showGlobe
        k.globeOnSpace = !prefs.showGlobe
        val numbers = if (landscape) prefs.numberRowLand else prefs.numberRow
        k.setLayout(Layouts.build(layer, numbers, lang), "$layer|$numbers|$lang|${prefs.showGlobe}")
        k.shiftState = if (layer == Layer.LETTERS) shift else 0
        k.spaceLabel = if (lang == "pt") "Português" else "English"
    }

    private fun setEnterKey(ei: EditorInfo?) {
        val k = kb ?: return
        val opts = ei?.imeOptions ?: 0
        val action = opts and EditorInfo.IME_MASK_ACTION
        val noAction = (opts and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        k.enterKind = when (action) {
            EditorInfo.IME_ACTION_SEARCH -> 1
            EditorInfo.IME_ACTION_SEND -> 2
            EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_PREVIOUS -> 3
            EditorInfo.IME_ACTION_DONE -> 4
            else -> 0
        }
        k.enterAccent = k.enterKind != 0 && !noAction
    }

    private fun updateAutoShift() {
        if (!prefs.autoCap || shift == 2 || layer != Layer.LETTERS) return
        val ic = currentInputConnection ?: return
        val ei = currentInputEditorInfo ?: return
        if (ei.inputType == InputType.TYPE_NULL) return
        val ns = if (ic.getCursorCapsMode(ei.inputType) != 0) 1 else 0
        if (ns != shift) { shift = ns; kb?.shiftState = ns }
    }

    // ------------------------------------------------------------------ teclas

    override fun onText(text: String) {
        val ic = currentInputConnection ?: return
        if (text.isEmpty()) return
        val c = text[0]
        val plain = text.length == 1 && (c.isLetterOrDigit() || c == '\'' || c == '’')
        ic.beginBatchEdit()
        if (phantomSpace && c.isLetterOrDigit()) {
            val b = ic.getTextBeforeCursor(1, 0)?.toString() ?: ""
            if (b.isNotEmpty() && !b[0].isWhitespace()) ic.commitText(" ", 1)
        }
        phantomSpace = false
        if (plain) {
            gestureWord = null
            ic.commitText(text, 1)
            lastCorrection = null
            justAutoSpaced = false
        } else {
            finishWord(ic, text, true)
        }
        ic.endBatchEdit()
        if (shift == 1) { shift = 0; kb?.shiftState = 0 }
        if (!plain) updateAutoShift()
        refreshSuggestions()
    }

    override fun onKeyCode(code: Int) {
        when (code) {
            K.SHIFT -> {
                val now = SystemClock.uptimeMillis()
                shift = when (shift) {
                    0 -> { lastShiftTap = now; 1 }
                    1 -> if (now - lastShiftTap < 350) 2 else 0
                    else -> 0
                }
                kb?.shiftState = shift
            }
            K.DELETE -> backspace()
            K.SPACE -> spaceKey()
            K.ENTER -> enterKey()
            K.SYM -> { layer = Layer.SYMBOLS; applyLayout() }
            K.ABC -> { layer = Layer.LETTERS; applyLayout(); updateAutoShift() }
            K.SYM2 -> { layer = Layer.SYMBOLS2; applyLayout() }
            K.GLOBE -> toggleLanguage()
        }
    }

    override fun onCursor(delta: Int) {
        val code = if (delta > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        repeat(kotlin.math.abs(delta)) { sendDownUpKeyEvents(code) }
        lastCorrection = null
        phantomSpace = false; gestureWord = null
    }

    override fun onGesture(xs: FloatArray, ys: FloatArray, centers: Map<Char, FloatArray>) {
        val ic = currentInputConnection ?: return
        gestureCount++
        val capMode = shift
        val before = ic.getTextBeforeCursor(48, 0)?.toString() ?: ""
        val cur = trailingToken(before).first
        val prev = if (cur.isEmpty()) prevWordOf(before, before.length) else cur
        predictor.decodeGesture(xs, ys, centers, prev) { res -> commitGesture(res, capMode) }
    }

    override fun onGesturePreview(xs: FloatArray, ys: FloatArray, centers: Map<Char, FloatArray>) {
        if (!suggestOn) return
        val before = currentInputConnection?.getTextBeforeCursor(48, 0)?.toString() ?: ""
        val cur = trailingToken(before).first
        val prev = if (cur.isEmpty()) prevWordOf(before, before.length) else cur
        val id = gestureCount
        predictor.previewGesture(xs, ys, centers, prev) { res ->
            if (id != gestureCount || res.isEmpty()) return@previewGesture     // já soltou o dedo
            fun s(i: Int) = res.getOrNull(i)?.let { Slot(if (shift == 1) it.replaceFirstChar { c -> c.uppercase() } else it, bold = i == 0) }
            top?.setSlots(listOf(s(1), s(0), s(2)))
        }
    }

    private fun commitGesture(res: List<String>, capMode: Int) {
        if (res.isEmpty()) { refreshSuggestions(); return }
        val ic = currentInputConnection ?: return
        fun cased(w: String) = when (capMode) { 2 -> w.uppercase(); 1 -> w.replaceFirstChar { it.uppercase() }; else -> w }
        val word = cased(res[0])
        ic.beginBatchEdit()
        var before = ic.getTextBeforeCursor(48, 0)?.toString() ?: ""
        if (trailingToken(before).first.isNotEmpty()) {
            finishWord(ic, " ", true)          // estava no meio de uma palavra tocada: fecha ela
            before = ic.getTextBeforeCursor(48, 0)?.toString() ?: ""
        } else if (before.isNotEmpty() && !before.last().isWhitespace() && before.last() !in "([{\"'¿¡@#/") {
            ic.commitText(" ", 1)
            before += " "
        }
        ic.commitText(word, 1)
        ic.endBatchEdit()
        if (learnOn) predictor.learn(word, prevWordOf(before, before.length))
        gestureWord = word
        gestureAlts = res.map { cased(it) }
        phantomSpace = true
        lastCorrection = null
        justAutoSpaced = false
        if (shift == 1) { shift = 0; kb?.shiftState = 0 }
        refreshSuggestions()
    }

    override fun onGlobeLong() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }

    private fun toggleLanguage() {
        lang = if (lang == "pt") "en" else "pt"
        prefs.language = lang
        predictor.setLanguage(lang)
        applyLayout()
        refreshSuggestions()
    }

    private fun spaceKey() {
        val ic = currentInputConnection ?: return
        phantomSpace = false
        val now = SystemClock.uptimeMillis()
        ic.beginBatchEdit()
        val before = ic.getTextBeforeCursor(3, 0)?.toString() ?: ""
        val dbl = prefs.doubleSpacePeriod && smartPunct && now - lastSpaceTime < 600 && before.length >= 2 &&
            before.last() == ' ' && (before[before.length - 2].isLetterOrDigit() || before[before.length - 2] in ")]\"'")
        if (dbl) {
            ic.deleteSurroundingText(1, 0)
            ic.commitText(". ", 1)
            lastCorrection = null; justAutoSpaced = false; lastSpaceTime = 0
        } else {
            finishWord(ic, " ", true)
            lastSpaceTime = now
        }
        ic.endBatchEdit()
        if (shift == 1) { shift = 0; kb?.shiftState = 0 }
        updateAutoShift()
        refreshSuggestions()
    }

    private fun enterKey() {
        val ic = currentInputConnection ?: return
        phantomSpace = false; gestureWord = null
        val ei = currentInputEditorInfo
        ic.beginBatchEdit()
        finishWord(ic, "\n", false)
        ic.endBatchEdit()
        val opts = ei?.imeOptions ?: 0
        val action = opts and EditorInfo.IME_MASK_ACTION
        if ((opts and EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0 && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
        if (shift == 1) { shift = 0; kb?.shiftState = 0 }
        updateAutoShift()
        refreshSuggestions()
    }

    private fun backspace() {
        val ic = currentInputConnection ?: return
        ic.beginBatchEdit()
        var handled = false
        val gw = gestureWord
        if (gw != null) {
            val before = ic.getTextBeforeCursor(48, 0)?.toString() ?: ""
            if (trailingToken(before).first == gw) {
                ic.deleteSurroundingText(gw.length, 0)   // apaga a palavra deslizada inteira
                handled = true
            }
            gestureWord = null; phantomSpace = false
        }
        val lc = if (handled) null else lastCorrection
        if (lc != null) {
            val tail = lc.corrected + lc.sep
            val before = ic.getTextBeforeCursor(tail.length, 0)?.toString()
            if (before == tail) {
                // desfaz a autocorreção: volta ao que foi digitado e não corrige essa palavra de novo
                ic.deleteSurroundingText(tail.length, 0)
                ic.commitText(lc.original, 1)
                if (learnOn) predictor.accept(lc.original)
                handled = true
            }
            lastCorrection = null
        }
        if (!handled) {
            val sel = ic.getSelectedText(0)
            if (!sel.isNullOrEmpty()) {
                ic.commitText("", 1)
            } else {
                val b = ic.getTextBeforeCursor(1, 0)
                if (b.isNullOrEmpty()) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL) else ic.deleteSurroundingTextInCodePoints(1, 0)
            }
        }
        justAutoSpaced = false
        ic.endBatchEdit()
        updateAutoShift()
        refreshSuggestions()
    }

    // ------------------------------------------------------------------ palavra / corretor

    /** Palavra no fim do texto (letras, números e apóstrofo) e onde ela começa. */
    private fun trailingToken(s: String): Pair<String, Int> {
        var i = s.length
        while (i > 0) {
            val ch = s[i - 1]
            if (ch.isLetterOrDigit() || ch == '\'' || ch == '’') i-- else break
        }
        var start = i
        while (start < s.length && (s[start] == '\'' || s[start] == '’')) start++
        return s.substring(start) to start
    }

    private fun prevWordOf(before: String, start: Int): String? {
        val head = before.substring(0, start)
        if (head.isEmpty() || !head.last().isWhitespace() || head.last() == '\n') return null
        val t = head.trimEnd()
        if (t.isEmpty()) return null
        val w = trailingToken(t).first
        return if (w.isEmpty() || w.any { it.isDigit() }) null else w
    }

    private fun matchCase(candidate: String, typed: String): String = when {
        typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> candidate.uppercase()
        typed.isNotEmpty() && typed[0].isUpperCase() -> candidate.replaceFirstChar { it.uppercase() }
        else -> candidate
    }

    private fun isSentenceStart(before: String, word: String): Boolean {
        val head = before.dropLast(word.length).trimEnd(' ', '\t')
        if (head.isEmpty()) return before.length < 48
        val last = head.last()
        return last == '.' || last == '!' || last == '?' || last == '\n'
    }

    private fun autoCorrectFor(word: String, before: String): String? {
        if (!autocorrectOn || word.length < 2 || word.any { it.isDigit() }) return null
        if (word.drop(1).any { it.isUpperCase() }) return null            // SIGLAS, camelCase
        if (word[0].isUpperCase() && !isSentenceStart(before, word)) return null   // provável nome próprio
        val c = predictor.correction(word, strict = word[0].isUpperCase()) ?: return null
        return matchCase(c, word)
    }

    /**
     * Fecha a palavra que está sendo digitada (autocorreção, aprendizado, pontuação colada) e insere [sep].
     * Com [commitSep] == false só aplica a correção (usado no Enter).
     */
    private fun finishWord(ic: InputConnection, sep: String, commitSep: Boolean) {
        val before = ic.getTextBeforeCursor(48, 0)?.toString() ?: ""
        val (word, start) = trailingToken(before)
        val swiped = word.isNotEmpty() && word == gestureWord       // já foi aprendida ao deslizar
        val fix = if (word.isNotEmpty() && !swiped) autoCorrectFor(word, before) else null
        gestureWord = null
        if (fix != null && fix != word) {
            ic.deleteSurroundingText(word.length, 0)
            ic.commitText(if (commitSep) fix + sep else fix, 1)
            lastCorrection = if (commitSep) Correction(word, fix, sep) else null
            if (learnOn) predictor.learn(fix, prevWordOf(before, start))
        } else {
            if (learnOn && !swiped && word.length >= 2 && word.none { it.isDigit() }) predictor.learn(word, prevWordOf(before, start))
            if (commitSep) {
                if (justAutoSpaced && sep.length == 1 && sep[0] in ".,!?;:" && before.endsWith(" ")) ic.deleteSurroundingText(1, 0)
                ic.commitText(sep, 1)
            }
            lastCorrection = null
        }
        justAutoSpaced = false
    }

    // ------------------------------------------------------------------ sugestões

    private fun refreshSuggestions() {
        val t = top ?: return
        if (!suggestOn || !predictor.isReady) { shownSlots = emptyList(); t.setSlots(emptyList()); return }
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(48, 0)?.toString() ?: ""
        val (word, start) = trailingToken(before)
        val out = arrayOfNulls<Slot>(3)   // esquerda, centro (destaque), direita
        val gw = gestureWord
        if (gw != null && word == gw) {
            val others = gestureAlts.filter { it != gw }
            out[0] = others.getOrNull(0)?.let { Slot(it) }
            out[1] = Slot(gw, bold = true)
            out[2] = others.getOrNull(1)?.let { Slot(it) }
        } else if (word.isNotEmpty()) {
            if (word.none { it.isDigit() }) {
                val valid = predictor.isValid(word)
                val comps = predictor.complete(word, 3).map { matchCase(it, word) }
                val strict = word[0].isUpperCase()
                var corr: String? = null
                if (!valid) {
                    if (predictor.hasCached(word, strict)) corr = predictor.cachedCorrection(word, strict)?.let { matchCase(it, word) }
                    else if (word.length >= 3) predictor.correctionAsync(word, strict) { if (trailingTokenNow() == word) refreshSuggestions() }
                }
                when {
                    valid -> { out[0] = comps.getOrNull(0)?.let { Slot(it) }; out[1] = Slot(word, bold = true); out[2] = comps.getOrNull(1)?.let { Slot(it) } }
                    corr != null -> {
                        out[0] = Slot(word, literal = true); out[1] = Slot(corr, bold = true)
                        out[2] = comps.firstOrNull { it != corr }?.let { Slot(it) }
                    }
                    comps.isNotEmpty() -> {
                        out[0] = Slot(word, literal = true); out[1] = Slot(comps[0], bold = true); out[2] = comps.getOrNull(1)?.let { Slot(it) }
                    }
                    else -> out[1] = Slot(word, literal = true)
                }
            }
        } else if (before.endsWith(" ")) {
            val next = predictor.nextWords(prevWordOf(before, before.length), 3)
            val cap = shift == 1
            fun s(i: Int) = next.getOrNull(i)?.let { Slot(if (cap) it.replaceFirstChar { c -> c.uppercase() } else it) }
            out[0] = s(1); out[1] = s(0); out[2] = s(2)
        }
        shownSlots = out.toList()
        t.setSlots(shownSlots)
    }

    private fun trailingTokenNow(): String {
        val before = currentInputConnection?.getTextBeforeCursor(48, 0)?.toString() ?: return ""
        return trailingToken(before).first
    }

    override fun onSlot(index: Int) {
        val s = shownSlots.getOrNull(index) ?: return
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(48, 0)?.toString() ?: ""
        val (word, start) = trailingToken(before)
        val gw = gestureWord
        if (gw != null && word == gw) {
            // troca a palavra deslizada por outra opção, sem espaço extra
            ic.beginBatchEdit()
            ic.deleteSurroundingText(word.length, 0)
            ic.commitText(s.text, 1)
            ic.endBatchEdit()
            gestureWord = s.text
            phantomSpace = true
            refreshSuggestions()
            return
        }
        ic.beginBatchEdit()
        if (word.isNotEmpty()) ic.deleteSurroundingText(word.length, 0)
        if (s.literal && learnOn) predictor.accept(word)
        ic.commitText(s.text + " ", 1)
        ic.endBatchEdit()
        if (learnOn && !s.literal) predictor.learn(s.text, prevWordOf(before, start))
        lastCorrection = null
        justAutoSpaced = true
        if (shift == 1) { shift = 0; kb?.shiftState = 0 }
        updateAutoShift()
        refreshSuggestions()
    }

    // ------------------------------------------------------------------ ferramentas e painéis

    override fun onToggle() {
        val t = top ?: return
        if (t.toolsMode) closePanel(true) else t.toolsMode = true
    }

    override fun onTool(id: Int) {
        when (id) {
            TopBar.TOOL_HEIGHT -> if (heightStrip != null) closeHeight() else openHeight()
            else -> if (panelKind == id) closePanel(false) else openPanel(id)
        }
    }

    private fun openPanel(id: Int) {
        val frame = content ?: return
        val k = kb ?: return
        closeHeight()
        val p = panels.getOrPut(id) {
            when (id) {
                TopBar.TOOL_EMOJI -> EmojiPanel(this, uiTheme, this, prefs)
                TopBar.TOOL_CLIPBOARD -> ClipboardPanel(this, uiTheme, this, clipStore, prefs)
                TopBar.TOOL_SETTINGS -> QuickPanel(this, uiTheme, this, prefs)
                TopBar.TOOL_TRANSLATE -> TranslatePanel(this, uiTheme, this, prefs)
                else -> EditPanel(this, uiTheme, this)
            }
        }
        panel?.let { it.onHide(); frame.removeView(it) }
        k.cancelTouches()
        k.dismissPopups()
        k.visibility = View.INVISIBLE
        frame.addView(p, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, panelHeight()))
        panel = p
        panelKind = id
        top?.activeTool = id
        top?.toolsMode = true
        p.onShow()
    }

    private fun closePanel(exitTools: Boolean) {
        val frame = content
        closeHeight()
        panel?.let { it.onHide(); frame?.removeView(it) }
        panel = null
        panelKind = -1
        kb?.visibility = View.VISIBLE
        top?.activeTool = -1
        if (exitTools) top?.toolsMode = false
    }

    // PanelHost
    override fun connection(): InputConnection? = currentInputConnection

    override fun commit(text: String) {
        currentInputConnection?.commitText(text, 1)
        lastCorrection = null
        refreshSuggestions()
    }

    override fun sendKey(code: Int, meta: Int) {
        val ic = currentInputConnection ?: return
        val t = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, meta))
    }

    override fun closePanel() = closePanel(true)

    override fun openHeight() {
        closePanel(false)
        val root = rootView ?: return
        val strip = HeightStrip(this, uiTheme, if (landscape) prefs.heightPctLand else prefs.heightPct,
            { if (landscape) prefs.heightPctLand = it else prefs.heightPct = it },
            if (landscape) prefs.marginLand else null, { prefs.marginLand = it }) { closeHeight(); top?.toolsMode = false }
        heightStrip = strip
        root.addView(strip, 1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48f).toInt()))
        top?.toolsMode = true
        top?.activeTool = TopBar.TOOL_HEIGHT
    }

    private fun closeHeight() {
        val s = heightStrip ?: return
        rootView?.removeView(s)
        heightStrip = null
        top?.activeTool = -1
    }

    override fun openSettings(page: String?) {
        closePanel(true)
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("page", page))
    }

    override fun askPhotoAccess() {
        closePanel(true)
        startActivity(Intent(this, PhotoPermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun sendImage(uri: Uri, mime: String) {
        val field = currentInputEditorInfo
        Thumbs.exec.execute {
            val shared = try { shareable(uri, mime) } catch (_: Exception) { null }
            uiPost.post {
                if (shared == null) { toast("Não consegui abrir essa imagem."); return@post }
                val desc = ClipDescription("imagem", arrayOf(mime))
                val ic = currentInputConnection
                val accepts = field === currentInputEditorInfo && field?.contentMimeTypes?.any { ClipDescription.compareMimeTypes(mime, it) } == true
                val sent = accepts && ic != null && try {
                    ic.commitContent(InputContentInfo(shared, desc, null), InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
                } catch (_: Exception) { false }
                if (!sent) {
                    try {
                        clipManager?.setPrimaryClip(ClipData.newUri(contentResolver, "imagem", shared))
                        toast("Este app não aceita imagem do teclado. Copiei: segure no campo e toque em Colar.")
                    } catch (_: Exception) { toast("Este app não aceita imagem do teclado.") }
                }
            }
        }
    }

    /** Endereço que o outro app pode ler. Prints são copiados para o cache (guarda só os últimos). */
    private fun shareable(uri: Uri, mime: String): Uri {
        val file = if (uri.scheme == "file") File(uri.path!!) else {
            val dir = File(cacheDir, "shots").apply { mkdirs() }
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(8)?.forEach { it.delete() }
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "png"
            File(dir, "captura_${uri.lastPathSegment}.$ext").also { f ->
                contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            }
        }
        return FileProvider.getUriForFile(this, "$packageName.files", file)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
