package com.joojdevs.keys

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View

/** Uma sugestão na barra. [literal] = exatamente o que foi digitado (mostrado entre aspas). */
class Slot(val text: String, val literal: Boolean = false, val bold: Boolean = false) {
    val label get() = if (literal) "“$text”" else text
}

/**
 * Barra acima das teclas.
 *  - em pé: botão à esquerda alterna entre 3 sugestões e as ferramentas
 *  - deitado: sobra largura, então mostra as sugestões à esquerda e as ferramentas à direita ao mesmo tempo
 */
class TopBar(ctx: Context) : View(ctx) {

    interface Listener {
        fun onSlot(index: Int)
        fun onTool(id: Int)
        fun onToggle()
    }

    companion object {
        const val TOOL_EMOJI = 0
        const val TOOL_TRANSLATE = 1
        const val TOOL_CLIPBOARD = 2
        const val TOOL_EDIT = 3
        const val TOOL_HEIGHT = 4
        const val TOOL_SETTINGS = 5
        /** Todos os botões, na ordem da barra. O de ajustes fica sempre, para ninguém se trancar do lado de fora. */
        val ALL = listOf(TOOL_EMOJI, TOOL_TRANSLATE, TOOL_CLIPBOARD, TOOL_EDIT, TOOL_HEIGHT, TOOL_SETTINGS)
        fun visible(hidden: Set<Int>) = ALL.filter { it == TOOL_SETTINGS || it !in hidden }
        fun iconOf(id: Int) = when (id) {
            TOOL_EMOJI -> Icons.EMOJI; TOOL_TRANSLATE -> Icons.TRANSLATE; TOOL_CLIPBOARD -> Icons.CLIPBOARD
            TOOL_EDIT -> Icons.EDIT; TOOL_HEIGHT -> Icons.HEIGHT; else -> Icons.SETTINGS
        }
        private const val SLOTS = 3
        private const val NONE = -2
        private const val TOGGLE = -1
        private const val TOOL_BASE = 100     // toque em ferramenta = 100 + id
    }

    var listener: Listener? = null
    var theme = KbTheme(false)
        set(v) { field = v; invalidate() }

    /** Botões que aparecem, em ordem */
    var tools: List<Int> = ALL
        set(v) { if (field != v) { field = v; pressed = NONE; invalidate() } }

    /** Em pé: false = sugestões, true = ferramentas */
    var toolsMode = false
        set(v) { field = v; pressed = NONE; invalidate() }

    var landscape = false
        set(v) { field = v; requestLayout(); invalidate() }

    /** Margem lateral (alinha com o teclado centralizado da paisagem) */
    var sideInset = 0f
        set(v) { field = v; invalidate() }

    /** Ferramenta com painel aberto (-1 = nenhuma) */
    var activeTool = -1
        set(v) { field = v; invalidate() }

    private var slots: List<Slot?> = listOf(null, null, null)
    private var pressed = NONE
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val r = RectF()
    private val btnW = ctx.dp(48f)

    /** [items] em ordem de exibição (esquerda → direita); o do meio é o destaque. */
    fun setSlots(items: List<Slot?>) {
        slots = List(SLOTS) { items.getOrNull(it) }
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), context.dpi(if (landscape) 40f else 46f))
    }

    private val showSlots get() = landscape || !toolsMode
    private val showTools get() = landscape || toolsMode
    private fun left() = sideInset + (if (landscape) 0f else btnW)
    private fun right() = width - sideInset
    /** Onde acabam as sugestões e começam as ferramentas */
    private fun split() = if (!landscape) (if (toolsMode) left() else right()) else right() - minOf((right() - left()) * 0.44f, tools.size * context.dp(56f))

    private fun hit(x: Float): Int {
        if (!landscape && x < left()) return TOGGLE
        val s = split()
        return if (showSlots && x < s) ((x - left()) / ((s - left()) / SLOTS)).toInt().coerceIn(0, SLOTS - 1)
        else TOOL_BASE + tools[((x - s) / ((right() - s) / tools.size)).toInt().coerceIn(0, tools.size - 1)]
    }

    override fun onDraw(c: Canvas) {
        if (theme.photo == null) c.drawColor(theme.bg)
        val cy = height / 2f
        if (!landscape) {
            val bx = sideInset + btnW / 2 - context.dp(1f)
            p.style = Paint.Style.FILL
            p.color = if (pressed == TOGGLE) theme.fnPressed else theme.fn
            r.set(bx - context.dp(16f), cy - context.dp(14f), bx + context.dp(16f), cy + context.dp(14f))
            c.drawRoundRect(r, context.dp(8f), context.dp(8f), p)
            p.color = theme.hint
            Icons.draw(c, if (toolsMode) Icons.BACK else Icons.TOOLS, bx, cy, context.dp(16f), p)
        }
        if (showSlots) drawSlots(c, cy)
        if (showTools) drawTools(c, cy)
    }

    private fun drawTools(c: Canvas, cy: Float) {
        val x0 = split()
        val cw = (right() - x0) / tools.size
        for ((n, i) in tools.withIndex()) {
            val cx = x0 + (n + 0.5f) * cw
            val active = i == activeTool
            p.style = Paint.Style.FILL
            p.color = if (pressed == TOOL_BASE + i) theme.fnPressed else if (active) withAlpha(theme.accent, 0x33) else theme.fn
            c.drawCircle(cx, cy, minOf(context.dp(if (landscape) 15f else 18f), cw / 2 - context.dp(2f)), p)
            p.color = if (active) theme.accent else theme.text
            Icons.draw(c, iconOf(i), cx, cy, context.dp(if (landscape) 17f else 20f), p)
        }
    }

    private fun drawSlots(c: Canvas, cy: Float) {
        val x0 = left()
        val cw = (split() - x0) / SLOTS
        for (i in 0 until SLOTS) {
            val l = x0 + i * cw
            if (pressed == i && slots[i] != null) {
                p.style = Paint.Style.FILL
                p.color = theme.fnPressed
                r.set(l + context.dp(3f), context.dp(5f), l + cw - context.dp(3f), height - context.dp(5f))
                c.drawRoundRect(r, context.dp(10f), context.dp(10f), p)
            }
            val s = slots[i] ?: continue
            p.style = Paint.Style.FILL
            p.color = if (i == 1 && !s.literal) theme.accent else theme.text
            p.textSize = context.sp(if (landscape) 16f else 18f)
            p.typeface = if (s.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            val shown = TextUtils.ellipsize(s.label, TextPaint(p), cw - context.dp(12f), TextUtils.TruncateAt.END).toString()
            val fm = p.fontMetrics
            c.drawText(shown, l + cw / 2, cy - (fm.ascent + fm.descent) / 2, p)
            p.typeface = Typeface.DEFAULT
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val l = listener ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = hit(e.x); invalidate() }
            MotionEvent.ACTION_MOVE -> { if (pressed != NONE && hit(e.x) != pressed) { pressed = NONE; invalidate() } }
            MotionEvent.ACTION_UP -> {
                val was = pressed
                pressed = NONE
                invalidate()
                when {
                    was == NONE || was != hit(e.x) -> { }
                    was == TOGGLE -> l.onToggle()
                    was >= TOOL_BASE -> l.onTool(was - TOOL_BASE)
                    slots[was] != null -> l.onSlot(was)
                }
            }
            MotionEvent.ACTION_CANCEL -> { pressed = NONE; invalidate() }
        }
        return true
    }
}
