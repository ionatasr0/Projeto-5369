package com.joojdevs.keys

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.SparseArray
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.PopupWindow
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Teclado desenhado direto no Canvas (leve para aparelhos com 4 GB de RAM).
 *  - visual de teclas arredondadas, estilo Samsung
 *  - balão de letra ao tocar, estilo Apple
 *  - segurar a tecla abre as variações (acentos); deslize e solte para escolher
 *  - multitoque, repetição do apagar, deslizar no espaço move o cursor
 */
class KeyboardView(ctx: Context) : View(ctx) {

    interface Listener {
        fun onText(text: String)
        fun onKeyCode(code: Int)
        fun onCursor(delta: Int)
        fun onGlobeLong()
        fun onGesture(xs: FloatArray, ys: FloatArray, centers: Map<Char, FloatArray>)
        /** Enquanto o dedo ainda desliza: palpite ao vivo na barra. */
        fun onGesturePreview(xs: FloatArray, ys: FloatArray, centers: Map<Char, FloatArray>)
    }

    private val balloonCache = HashMap<String, android.graphics.Bitmap>()
    var listener: Listener? = null
    var theme: KbTheme = KbTheme(false)
        set(v) { field = v; balloonCache.clear(); invalidate() }
    /** false = só amostra (tela de temas): não reage a toques */
    var interactive = true
    /** 1 = tamanho normal do balão */
    var balloonScale = 1f
    /** Vibração e som (null na prévia dos ajustes) */
    var feedback: Feedback? = null
    var showPreview = true
    var spaceSwipe = true
    var gestureTyping = true
    var shiftState = 0          // 0 off, 1 uma vez, 2 caps lock
        set(v) { if (field != v) { field = v; invalidate() } }
    var spaceLabel = ""
        set(v) { field = v; invalidate() }
    var enterKind = 0           // 0 enter, 1 busca, 2 enviar, 3 próximo/ir, 4 ok
    var enterAccent = false
        set(v) { field = v; invalidate() }
    var rowHeightPx = ctx.dp(52f)
        set(v) { field = v; requestLayout() }

    private class KR(val key: Key, val row: Int) {
        var l = 0f; var t = 0f; var r = 0f; var b = 0f
        var hl = 0f; var hr = 0f
    }

    private class Ptr {
        var kr: KR? = null
        var downX = 0f; var downY = 0f
        var lastX = 0f; var accum = 0f
        var cursorMode = false
        var alt: List<String>? = null
        var altIdx = 0
        var longFired = false
        var longR: Runnable? = null
        var repeatR: Runnable? = null
        var canGesture = false
        var gesture = false
        var gx = FloatArray(128); var gy = FloatArray(128); var gn = 0
        fun addPt(x: Float, y: Float) {
            if (gn == gx.size) { gx = gx.copyOf(gn * 2); gy = gy.copyOf(gn * 2) }
            gx[gn] = x; gy[gn] = y; gn++
        }
    }

    private var rows: List<List<Key>> = emptyList()
    private var krows: Array<Array<KR>> = emptyArray()
    private val ptrs = SparseArray<Ptr>()
    private val handler = Handler(Looper.getMainLooper())

    private var padTop = ctx.dp(4f)
    private var padBottom = ctx.dp(6f)
    private val padSide = ctx.dp(3f)
    private var gapH = ctx.dp(6f)
    private var gapV = ctx.dp(9f)
    private var radius = ctx.dp(9f)

    /** Paisagem: teclas mais baixas e teclado centralizado, como no teclado da Samsung. */
    var compact = false
        set(v) {
            field = v
            padTop = context.dp(if (v) 3f else 4f); padBottom = context.dp(if (v) 4f else 6f)
            gapH = context.dp(if (v) 5f else 6f); gapV = context.dp(if (v) 5f else 9f); radius = context.dp(if (v) 8f else 9f)
            requestLayout(); if (width > 0) computeRects(width); invalidate()
        }
    var sideInset = 0f
        set(v) { field = v; if (width > 0) computeRects(width); invalidate() }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val ico = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rectF = RectF()

    // popups
    var globeOnSpace = false
    private var altGen = 0
    private class Balloon(val owner: Ptr, val bmp: android.graphics.Bitmap, val x: Float, val y: Float, val shownAt: Long) {
        var expire: Runnable? = null
    }
    private val balloons = ArrayList<Balloon>(4)
    private var overlay: PopupWindow? = null
    private var overlayView: BalloonLayer? = null
    private var overlayHeadroom = 0
    private val trail = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val trailPath = Path()
    private var letterPitch = 1f
    private var lastPreviewAt = 0L
    private var overlayX = 0
    private var overlayY = 0
    private val MIN_BALLOON_MS = 70L
    private var altPopup: PopupWindow? = null
    private var altView: AltBar? = null
    private val loc = IntArray(2)

    // ------------------------------------------------------------------ layout

    private var layoutId = ""

    /** Troca as teclas. Com o mesmo [id] não faz nada: o app pode reiniciar o campo com o dedo ainda na tecla. */
    fun setLayout(newRows: List<List<Key>>, id: String = "") {
        if (id.isNotEmpty() && id == layoutId) return
        layoutId = id
        cancelTouches()
        rows = newRows
        krows = Array(rows.size) { r -> Array(rows[r].size) { c -> KR(rows[r][c], r) } }
        requestLayout()
        if (width > 0) computeRects(width)
        invalidate()
    }

    fun contentHeight(): Int = (rows.size * rowHeightPx + padTop + padBottom).toInt()

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(wSpec), contentHeight())
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        computeRects(w)
    }

    private fun computeRects(w: Int) {
        val avail = w - 2 * (padSide + sideInset)
        for (r in krows.indices) {
            val row = krows[r]
            val sum = row.sumOf { it.key.w.toDouble() }.toFloat()
            val unit = avail / sum
            var x = padSide + sideInset
            val top = padTop + r * rowHeightPx
            for (kr in row) {
                val kw = kr.key.w * unit
                kr.l = x + gapH / 2; kr.r = x + kw - gapH / 2
                kr.t = top + gapV / 2; kr.b = top + rowHeightPx - gapV / 2
                x += kw
            }
            row.firstOrNull { it.key.isChar && it.key.label.length == 1 && it.key.label[0] in 'a'..'z' }?.let { letterPitch = it.r - it.l + gapH }
            // áreas de toque contínuas (sem buracos entre teclas)
            val real = row.filter { !it.key.isSpacer }
            for ((i, kr) in real.withIndex()) {
                kr.hl = if (i == 0) 0f else (real[i - 1].r + kr.l) / 2
                kr.hr = if (i == real.size - 1) w.toFloat() else (kr.r + real[i + 1].l) / 2
            }
        }
    }

    private fun keyAt(x: Float, y: Float): KR? {
        if (krows.isEmpty()) return null
        val ri = ((y - padTop) / rowHeightPx).toInt().coerceIn(0, krows.size - 1)
        for (kr in krows[ri]) {
            if (kr.key.isSpacer) continue
            if (x >= kr.hl && x < kr.hr) return kr
        }
        return krows[ri].lastOrNull { !it.key.isSpacer }
    }

    // ------------------------------------------------------------------ desenho

    private fun shifted(s: String) = if (shiftState != 0) s.uppercase() else s

    override fun onDraw(c: Canvas) {
        if (theme.photo == null) c.drawColor(theme.bg)   // com foto, o fundo é desenhado por trás de tudo
        val pressedKrs = ArrayList<KR>(4)
        for (i in 0 until ptrs.size()) ptrs.valueAt(i).let { if (!it.gesture) it.kr?.let { k -> pressedKrs.add(k) } }

        for (row in krows) for (kr in row) {
            val k = kr.key
            if (k.isSpacer) continue
            val pressed = pressedKrs.contains(kr)
            val isEnter = k.code == K.ENTER
            val isShift = k.code == K.SHIFT
            val bg = when {
                isEnter && enterAccent -> if (pressed) theme.accent and 0xCCFFFFFF.toInt() else theme.accent
                isShift && shiftState == 2 -> theme.accent
                k.isFn -> if (pressed) theme.fnPressed else theme.fn
                else -> if (pressed) theme.keyPressed else theme.key
            }
            // sombrinha embaixo (dá relevo sem custo)
            if (theme.shadow != 0) {
                fill.color = theme.shadow
                rectF.set(kr.l, kr.t + ctxDp(1f), kr.r, kr.b + ctxDp(1f))
                c.drawRoundRect(rectF, radius, radius, fill)
            }
            fill.color = bg
            rectF.set(kr.l, kr.t, kr.r, kr.b)
            c.drawRoundRect(rectF, radius, radius, fill)

            val cx = (kr.l + kr.r) / 2
            val cy = (kr.t + kr.b) / 2
            val onBg = if ((isEnter && enterAccent) || (isShift && shiftState == 2)) theme.onAccent else theme.text
            when {
                k.isChar -> {
                    txt.color = theme.text
                    txt.textSize = sp(if (compact) 19f else 24f)
                    drawCentered(c, shifted(k.label), cx, cy)
                    if (k.hint != null) {
                        txt.color = theme.hint
                        txt.textSize = sp(10f)
                        c.drawText(k.hint!!, kr.r - ctxDp(7f), kr.t + ctxDp(14f), txt)
                    }
                }
                k.code == K.SPACE -> {
                    if (spaceLabel.isNotEmpty()) {
                        txt.color = theme.hint; txt.textSize = sp(13f)
                        drawCentered(c, spaceLabel, cx, cy)
                    }
                }
                k.code == K.SHIFT -> {
                    ico.color = if (shiftState == 1) theme.accent else onBg
                    Icons.draw(c, if (shiftState == 2) Icons.CAPS else Icons.SHIFT, cx, cy, ctxDp(if (compact) 17f else 22f), ico)
                }
                k.code == K.DELETE -> { ico.color = onBg; Icons.draw(c, Icons.DELETE, cx, cy, ctxDp(24f), ico) }
                k.code == K.GLOBE -> { ico.color = onBg; Icons.draw(c, Icons.GLOBE, cx, cy, ctxDp(20f), ico) }
                k.code == K.ENTER -> {
                    ico.color = onBg
                    val kind = when (enterKind) { 1 -> Icons.SEARCH; 2 -> Icons.SEND; 3 -> Icons.NEXT; 4 -> Icons.CHECK; else -> Icons.ENTER }
                    Icons.draw(c, kind, cx, cy, ctxDp(22f), ico)
                }
                else -> {
                    txt.color = theme.text; txt.textSize = sp(15f)
                    drawCentered(c, k.label, cx, cy)
                }
            }
        }
        // rastro do deslizar para digitar
        for (i in 0 until ptrs.size()) {
            val p = ptrs.valueAt(i)
            if (!p.gesture || p.gn < 2) continue
            trailPath.reset()
            val from = maxOf(0, p.gn - 90)   // só o pedaço mais recente, como no Samsung
            trailPath.moveTo(p.gx[from], p.gy[from])
            for (j in from + 1 until p.gn) trailPath.lineTo(p.gx[j], p.gy[j])
            trail.color = theme.accent
            trail.alpha = 200
            trail.strokeWidth = ctxDp(5f)
            c.drawPath(trailPath, trail)
        }
    }

    private fun ctxDp(v: Float) = context.dp(v)
    private fun sp(v: Float) = context.sp(v)

    private fun drawCentered(c: Canvas, s: String, cx: Float, cy: Float) {
        val fm = txt.fontMetrics
        c.drawText(s, cx, cy - (fm.ascent + fm.descent) / 2, txt)
    }

    private fun invalidateKey(kr: KR) {
        invalidate((kr.l - 4).toInt(), (kr.t - 4).toInt(), (kr.r + 4).toInt(), (kr.b + ctxDp(4f)).toInt())
    }

    // ------------------------------------------------------------------ toque

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!interactive) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (e.actionMasked == MotionEvent.ACTION_DOWN && ptrs.size() > 0) cancelTouches()   // primeiro dedo: não pode ter sobrado nenhum
                val i = e.actionIndex
                down(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) {
                // o Android junta vários pontos num evento só; sem os do meio, traço rápido vira linha torta
                val p = ptrs.get(e.getPointerId(i))
                if (p != null && p.canGesture && p.alt == null)
                    for (h in 0 until e.historySize) p.addPt(e.getHistoricalX(i, h), e.getHistoricalY(i, h))
                move(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                up(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_CANCEL -> cancelAll()
        }
        return true
    }

    private fun tick() { feedback?.tick() }

    private fun down(id: Int, x: Float, y: Float) {
        for (i in 0 until ptrs.size()) if (ptrs.valueAt(i).gesture) return   // deslizando: ignora outro dedo
        val kr = keyAt(x, y) ?: return
        for (i in 0 until ptrs.size()) ptrs.valueAt(i).canGesture = false
        val p = Ptr()
        p.kr = kr; p.downX = x; p.downY = y; p.lastX = x
        p.canGesture = gestureTyping && ptrs.size() == 0 && kr.key.isChar && kr.key.label.length == 1 && kr.key.label[0] in 'a'..'z'
        if (p.canGesture) p.addPt(x, y)
        ptrs.get(id)?.let { stopTimers(it) }
        ptrs.put(id, p)
        invalidateKey(kr)
        feedback?.key()
        when (kr.key.code) {
            K.DELETE -> {
                listener?.onKeyCode(K.DELETE)
                val r = object : Runnable {
                    var n = 0
                    override fun run() {
                        // só continua enquanto este dedo estiver mesmo na tecla
                        if (ptrs.get(id) !== p || !isShown) return
                        listener?.onKeyCode(K.DELETE)
                        if (n++ % 3 == 0) feedback?.key()      // senão vira um zumbido só
                        if (ptrs.get(id) === p) handler.postDelayed(this, 45)
                    }
                }
                p.repeatR = r
                handler.postDelayed(r, 380)
            }
            K.SHIFT -> listener?.onKeyCode(K.SHIFT)
            K.GLOBE -> armLongPress(p, 450) { p.longFired = true; listener?.onGlobeLong() }
            K.SPACE -> if (globeOnSpace) armLongPress(p, 500) { p.longFired = true; tick(); listener?.onKeyCode(K.GLOBE) }
            0 -> {
                if (showPreview) showBalloon(kr, p)
                if (kr.key.alts.isNotEmpty()) armLongPress(p, 380) { showAlt(p) }
            }
        }
    }

    private fun armLongPress(p: Ptr, delay: Long, action: () -> Unit) {
        p.longR?.let { handler.removeCallbacks(it) }
        val r = Runnable { action() }
        p.longR = r
        handler.postDelayed(r, delay)
    }

    private fun move(id: Int, x: Float, y: Float) {
        val p = ptrs.get(id) ?: return
        val kr = p.kr ?: return
        if (p.alt != null) { updateAlt(p, x); return }

        if (kr.key.code == K.SPACE && spaceSwipe) {
            if (!p.cursorMode && abs(x - p.downX) > ctxDp(16f)) { p.longR?.let { handler.removeCallbacks(it) }; p.cursorMode = true; p.lastX = x; p.accum = 0f }
            if (p.cursorMode) {
                p.accum += x - p.lastX
                p.lastX = x
                val step = ctxDp(11f)
                val n = (p.accum / step).toInt()
                if (n != 0) { listener?.onCursor(n); p.accum -= n * step; tick() }
            }
            return
        }

        if (p.canGesture) {
            p.addPt(x, y)
            if (!p.gesture && ptrs.size() == 1 && hypot(x - p.downX, y - p.downY) > letterPitch * 0.85f) {
                p.gesture = true
                p.longR?.let { handler.removeCallbacks(it) }
                dismissPreviewFor(p, false)
                invalidateKey(kr)
            }
            if (p.gesture) {
                invalidate()
                val now = android.os.SystemClock.uptimeMillis()
                if (p.gn >= 8 && now - lastPreviewAt > 90) { lastPreviewAt = now; sendTrace(p, true) }
                return
            }
            // começou a andar: não abre os acentos no meio do deslize
            if (hypot(x - p.downX, y - p.downY) > letterPitch * 0.4f) p.longR?.let { handler.removeCallbacks(it) }
        }

        if (kr.key.isChar) {
            val nk = keyAt(x, y)
            if (nk != null && nk !== kr && nk.key.isChar) {
                p.longR?.let { handler.removeCallbacks(it) }
                invalidateKey(kr)
                p.kr = nk
                invalidateKey(nk)
                tick()
                if (showPreview) showBalloon(nk, p)
                if (nk.key.alts.isNotEmpty()) armLongPress(p, 380) { showAlt(p) }
            }
        }
    }

    private fun up(id: Int, x: Float, y: Float) {
        val p = ptrs.get(id) ?: return
        ptrs.remove(id)
        stopTimers(p)
        if (p.gesture) {
            invalidate()
            p.addPt(x, y)
            sendTrace(p, false)
            return
        }
        val kr = p.kr
        if (kr != null) invalidateKey(kr)
        val alt = p.alt
        if (alt != null) {
            listener?.onText(alt[p.altIdx])
            dismissAlt(true)
        } else if (kr != null && !p.cursorMode) {
            val k = kr.key
            when {
                k.isChar -> listener?.onText(shifted(k.label))
                k.code == K.SPACE -> if (!p.longFired) listener?.onKeyCode(K.SPACE)
                k.code == K.GLOBE -> if (!p.longFired) listener?.onKeyCode(K.GLOBE)
                k.code == K.ENTER || k.code == K.SYM || k.code == K.ABC || k.code == K.SYM2 -> listener?.onKeyCode(k.code)
            }
        }
        dismissPreviewFor(p, true)
    }

    /** Entrega o traço em unidades de tecla, para o decodificador não depender do tamanho da tela. */
    private fun sendTrace(p: Ptr, preview: Boolean) {
        if (p.gn < 2 || krows.isEmpty()) return
        val rh = rowHeightPx
        val xs = FloatArray(p.gn) { p.gx[it] / letterPitch }
        val ys = FloatArray(p.gn) { (p.gy[it] - padTop) / rh }
        val centers = HashMap<Char, FloatArray>(32)
        for (row in krows) for (k in row) {
            val l = k.key.label
            if (k.key.isChar && l.length == 1 && l[0] in 'a'..'z')
                centers[l[0]] = floatArrayOf((k.l + k.r) / 2 / letterPitch, ((k.t + k.b) / 2 - padTop) / rh)
        }
        if (preview) listener?.onGesturePreview(xs, ys, centers) else listener?.onGesture(xs, ys, centers)
    }

    /** Único jeito de esquecer um dedo: sempre desliga junto o repetidor do apagar e o toque longo. */
    private fun stopTimers(p: Ptr) {
        p.longR?.let { handler.removeCallbacks(it) }
        p.repeatR?.let { handler.removeCallbacks(it) }
        p.longR = null; p.repeatR = null
    }

    fun cancelTouches() {
        for (i in 0 until ptrs.size()) stopTimers(ptrs.valueAt(i))
        ptrs.clear()
        clearBalloons()
        dismissAlt()
        invalidate()
    }

    private fun cancelAll() { cancelTouches(); dismissPopups() }

    override fun onVisibilityChanged(v: View, visibility: Int) {
        super.onVisibilityChanged(v, visibility)
        if (visibility != VISIBLE) cancelTouches()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) cancelTouches()
    }

    // ------------------------------------------------------------------ balão estilo Apple

    /** Janela única e transparente por cima do teclado; os balões são só desenhados nela. */
    private inner class BalloonLayer(c: Context) : View(c) {
        override fun onDraw(c: Canvas) {
            for (i in balloons.indices) { val b = balloons[i]; c.drawBitmap(b.bmp, b.x, b.y, null) }
        }
    }

    private fun renderBalloon(path: Path, label: String, textX: Float, bubbleH: Float, pw: Int, ph: Int, pad: Float): android.graphics.Bitmap {
        val bm = android.graphics.Bitmap.createBitmap(pw, ph, android.graphics.Bitmap.Config.ARGB_8888)
        val c = Canvas(bm)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = theme.balloon
        paint.setShadowLayer(context.dp(6f), 0f, context.dp(2f), theme.balloonShadow)
        c.translate(pad, pad)
        c.drawPath(path, paint)
        paint.clearShadowLayer()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = context.dp(1f)
        paint.color = theme.balloonLine
        c.drawPath(path, paint)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = theme.balloonText; textSize = bubbleH * 0.66f }
        val fm = tp.fontMetrics
        c.drawText(label, textX, bubbleH * 0.52f - (fm.ascent + fm.descent) / 2, tp)
        return bm
    }

    private fun showBalloon(kr: KR, p: Ptr) {
        if (windowToken == null) return
        val keyW = kr.r - kr.l
        val keyH = kr.b - kr.t
        // sobra dos lados; perto da borda da tela, o que falta de um lado vai para o outro
        val ext = ctxDp(17f) * balloonScale
        val roomL = max(0f, kr.l - ctxDp(3f))
        val roomR = max(0f, width - kr.r - ctxDp(3f))
        var extL = min(ext, roomL)
        var extR = min(ext, roomR)
        if (extL < ext) extR = min(roomR, extR + (ext - extL)) else if (extR < ext) extL = min(roomL, extL + (ext - extR))
        val bh = max(keyH * 1.42f, ctxDp(54f)) * balloonScale
        val w = keyW + extL + extR
        val h = bh + keyH
        val pad = ctxDp(10f)
        val rad = ctxDp(13f)
        val rk = radius
        val neck = keyH * 0.32f
        val kl = extL
        val krr = extL + keyW
        val kb = h

        val path = Path()
        path.moveTo(kl + rk, kb)
        path.lineTo(krr - rk, kb)
        path.quadTo(krr, kb, krr, kb - rk)
        path.lineTo(krr, bh + neck)
        path.cubicTo(krr, bh + neck * 0.45f, w, bh + neck * 0.45f, w, bh)
        path.lineTo(w, rad)
        path.quadTo(w, 0f, w - rad, 0f)
        path.lineTo(rad, 0f)
        path.quadTo(0f, 0f, 0f, rad)
        path.lineTo(0f, bh)
        path.cubicTo(0f, bh + neck * 0.45f, kl, bh + neck * 0.45f, kl, bh + neck)
        path.lineTo(kl, kb - rk)
        path.quadTo(kl, kb, kl + rk, kb)
        path.close()
        val pw = (w + 2 * pad).toInt()
        val ph = (h + 2 * pad).toInt()
        val lbl = shifted(kr.key.label)
        val ck = "$lbl|$pw|$ph|${kl.toInt()}|${theme.balloon}|${theme.balloonText}"
        var bm = balloonCache[ck]
        if (bm == null) {
            if (balloonCache.size > 90) { balloonCache.clear() }
            bm = renderBalloon(path, lbl, w / 2, bh, pw, ph, pad)
            balloonCache[ck] = bm
        }
        // cabe o balão da fileira de cima, que sai para fora do teclado
        val headroom = (bh + pad + ctxDp(4f)).toInt()
        val layer = ensureOverlay(headroom) ?: return
        removeBalloon(p)
        val x = kr.l - extL - pad
        val y = overlayHeadroom + kr.t - bh - pad
        // um balão antigo ainda sumindo na mesma tecla sai na hora
        balloons.removeAll { old -> (old.x == x && old.y == y).also { if (it) old.expire?.let { r -> handler.removeCallbacks(r) } } }
        balloons.add(Balloon(p, bm, x, y, android.os.SystemClock.uptimeMillis()))
        layer.invalidate()
    }

    private fun ensureOverlay(headroom: Int): BalloonLayer? {
        val layer = overlayView ?: BalloonLayer(context).also { overlayView = it }
        val win = overlay ?: PopupWindow(layer, 1, 1, false).apply {
            isTouchable = false
            isClippingEnabled = false
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            animationStyle = 0
        }.also { overlay = it }
        getLocationInWindow(loc)
        val px = loc[0]
        val py = loc[1] - headroom
        val pw = width
        val ph = height + headroom
        overlayHeadroom = headroom
        try {
            if (!win.isShowing) {
                win.width = pw; win.height = ph
                win.showAtLocation(this, Gravity.NO_GRAVITY, px, py)
            } else if (win.width != pw || win.height != ph || overlayX != px || overlayY != py) {
                win.update(px, py, pw, ph)          // só quando o teclado muda de tamanho ou lugar
            }
        } catch (_: Exception) { return null }
        overlayX = px; overlayY = py
        return layer
    }

    private fun removeBalloon(p: Ptr) {
        val it = balloons.iterator()
        while (it.hasNext()) {
            val b = it.next()
            if (b.owner === p) { b.expire?.let { r -> handler.removeCallbacks(r) }; it.remove() }
        }
        overlayView?.invalidate()
    }

    /** Ao soltar: o balão some na hora, mas fica visível pelo menos [MIN_BALLOON_MS] em toques rápidos. */
    private fun dismissPreviewFor(p: Ptr, linger: Boolean) {
        val b = balloons.firstOrNull { it.owner === p } ?: return
        val left = MIN_BALLOON_MS - (android.os.SystemClock.uptimeMillis() - b.shownAt)
        if (!linger || left <= 0) { removeBalloon(p); return }
        val r = Runnable { balloons.remove(b); overlayView?.invalidate() }
        b.expire = r
        handler.postDelayed(r, left)
    }

    private fun clearBalloons() {
        for (b in balloons) b.expire?.let { handler.removeCallbacks(it) }
        balloons.clear()
        overlayView?.invalidate()
    }

    private fun dismissPreview() {
        clearBalloons()
        try { overlay?.dismiss() } catch (_: Exception) { }
    }

    // ------------------------------------------------------------------ variações (acentos)

    private inner class AltBar(c: Context) : View(c) {
        var items: List<String> = emptyList()   // ordem visual
        var selected = 0                        // índice visual
        var cellW = 0f
        private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        private val r = RectF()
        private val pad = c.dp(10f)
        init { setLayerType(LAYER_TYPE_SOFTWARE, null) }

        override fun onDraw(c: Canvas) {
            val w = items.size * cellW
            val h = height - 2 * pad
            bg.color = theme.balloon
            bg.setShadowLayer(context.dp(6f), 0f, context.dp(2f), theme.balloonShadow)
            r.set(pad, pad, pad + w, pad + h)
            c.drawRoundRect(r, context.dp(12f), context.dp(12f), bg)
            bg.clearShadowLayer()
            bg.style = Paint.Style.STROKE; bg.strokeWidth = context.dp(1f); bg.color = theme.balloonLine
            c.drawRoundRect(r, context.dp(12f), context.dp(12f), bg)
            bg.style = Paint.Style.FILL
            for ((i, s) in items.withIndex()) {
                val l = pad + i * cellW
                if (i == selected) {
                    bg.color = theme.accent
                    r.set(l + context.dp(3f), pad + context.dp(3f), l + cellW - context.dp(3f), pad + h - context.dp(3f))
                    c.drawRoundRect(r, context.dp(9f), context.dp(9f), bg)
                }
                tp.color = if (i == selected) theme.onAccent else theme.balloonText
                tp.textSize = context.dp(25f)
                val fm = tp.fontMetrics
                c.drawText(s, l + cellW / 2, pad + h / 2 - (fm.ascent + fm.descent) / 2, tp)
            }
        }
    }

    private var altLeft = 0f
    private var altCell = 0f
    private var altReversed = false

    private fun showAlt(p: Ptr) {
        val kr = p.kr ?: return
        if (windowToken == null) return
        val logical = kr.key.alts.map { shifted(it) }
        if (logical.isEmpty()) return
        p.alt = logical
        p.altIdx = 0
        p.longFired = true
        dismissPreviewFor(p, false)

        val n = logical.size
        val cellW = (kr.r - kr.l).coerceIn(ctxDp(38f), ctxDp(46f))
        val barW = n * cellW
        val leftHalf = (kr.l + kr.r) / 2 < width / 2f
        var barLeft = if (leftHalf) kr.l else kr.r - barW
        barLeft = barLeft.coerceIn(ctxDp(2f), max(ctxDp(2f), width - barW - ctxDp(2f)))
        altLeft = barLeft; altCell = cellW; altReversed = !leftHalf

        val av = altView ?: AltBar(context).also { altView = it }
        av.items = if (altReversed) logical.reversed() else logical
        av.cellW = cellW
        av.selected = if (altReversed) n - 1 else 0
        av.invalidate()

        val pad = ctxDp(10f)
        val barH = ctxDp(58f)
        getLocationInWindow(loc)
        val px = (loc[0] + barLeft - pad).toInt()
        val py = (loc[1] + kr.t - barH - ctxDp(8f) - pad).toInt()
        val pw = (barW + 2 * pad).toInt()
        val ph = (barH + 2 * pad).toInt()
        val popup = altPopup ?: PopupWindow(av, pw, ph, false).also {
            it.isTouchable = false
            it.isClippingEnabled = false
            it.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            altPopup = it
        }
        try {
            popup.width = pw; popup.height = ph
            if (popup.isShowing) { altGen++; av.animate().cancel(); av.alpha = 1f; av.scaleX = 1f; av.scaleY = 1f; popup.update(px, py, pw, ph) }
            else { popup.showAtLocation(this, Gravity.NO_GRAVITY, px, py); altGen++; av.animate().cancel(); av.alpha = 0.3f; av.animate().alpha(1f).setDuration(45).start() }
        } catch (_: Exception) { }
        tick()
    }

    private fun updateAlt(p: Ptr, x: Float) {
        val alt = p.alt ?: return
        val n = alt.size
        val v = ((x - altLeft) / altCell).toInt().coerceIn(0, n - 1)
        val logical = if (altReversed) n - 1 - v else v
        if (logical != p.altIdx) {
            p.altIdx = logical
            altView?.selected = v
            altView?.invalidate()
            tick()
        }
    }

    private fun dismissAlt(animated: Boolean = false) {
        val pop = altPopup
        val v = altView
        if (animated && pop != null && v != null && pop.isShowing) {
            val g = ++altGen
            v.animate().cancel()
            v.animate().alpha(0f).setDuration(70).withEndAction { if (g == altGen) try { pop.dismiss() } catch (_: Exception) { } }.start()
        } else { altGen++; v?.animate()?.cancel(); try { pop?.dismiss() } catch (_: Exception) { } }
    }

    fun dismissPopups() { dismissPreview(); dismissAlt() }

    override fun onDetachedFromWindow() {
        cancelAll()
        super.onDetachedFromWindow()
    }
}
