package com.joojdevs.keys

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View

/** Uma sugestão na barra. [literal] = exatamente o que foi digitado (mostrado entre aspas). */
class Slot(val text: String, val literal: Boolean = false, val bold: Boolean = false) {
    val label get() = if (literal) "“$text”" else text
}

/**
 * Barra acima das teclas. Dois modos:
 *  - sugestões: botão de ferramentas + 3 sugestões
 *  - ferramentas: botão de voltar + área de transferência, tradução, edição de texto, ajustes
 */
class TopBar(ctx: Context) : View(ctx) {

    interface Listener {
        fun onSlot(index: Int)
        fun onTool(id: Int)
        fun onToggle()
    }

    companion object {
        const val TOOL_CLIPBOARD = 0
        const val TOOL_TRANSLATE = 1
        const val TOOL_EDIT = 2
        const val TOOL_SETTINGS = 3
    }

    var listener: Listener? = null
    var theme = KbTheme(false)
        set(v) { field = v; invalidate() }

    /** false = sugestões, true = ferramentas */
    var toolsMode = false
        set(v) { field = v; pressed = -2; invalidate() }

    /** Ferramenta com painel aberto (-1 = nenhuma) */
    var activeTool = -1
        set(v) { field = v; invalidate() }

    private var slots: List<Slot?> = listOf(null, null, null)
    private var pressed = -2         // -1 = botão da esquerda, 0.. = slot/ferramenta
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val r = RectF()
    private val btnW = ctx.dp(48f)

    /** [items] em ordem de exibição (esquerda → direita); o do meio é o destaque. */
    fun setSlots(items: List<Slot?>) {
        slots = List(3) { items.getOrNull(it) }
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), context.dpi(44f))
    }

    private fun cellCount() = if (toolsMode) 4 else 3

    private fun hit(x: Float): Int {
        if (x < btnW) return -1
        val cw = (width - btnW) / cellCount()
        return ((x - btnW) / cw).toInt().coerceIn(0, cellCount() - 1)
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(theme.bg)
        val cy = height / 2f
        // botão da esquerda
        if (pressed == -1) { p.color = theme.fnPressed; r.set(context.dp(6f), context.dp(5f), btnW - context.dp(4f), height - context.dp(5f)); c.drawRoundRect(r, context.dp(10f), context.dp(10f), p) }
        p.color = theme.hint
        Icons.draw(c, if (toolsMode) Icons.BACK else Icons.TOOLS, btnW / 2 - context.dp(1f), cy, context.dp(20f), p)

        val cw = (width - btnW) / cellCount()
        for (i in 0 until cellCount()) {
            val l = btnW + i * cw
            val cx = l + cw / 2
            if (pressed == i) {
                p.color = theme.fnPressed
                r.set(l + context.dp(3f), context.dp(5f), l + cw - context.dp(3f), height - context.dp(5f))
                c.drawRoundRect(r, context.dp(10f), context.dp(10f), p)
            }
            if (toolsMode) {
                p.color = if (i == activeTool) theme.accent else theme.text
                val kind = when (i) { TOOL_CLIPBOARD -> Icons.CLIPBOARD; TOOL_TRANSLATE -> Icons.TRANSLATE; TOOL_EDIT -> Icons.EDIT; else -> Icons.SETTINGS }
                Icons.draw(c, kind, cx, cy, context.dp(22f), p)
            } else {
                val s = slots[i]
                if (s != null) {
                    p.color = theme.text
                    p.textSize = context.sp(17f)
                    p.typeface = if (s.bold || i == 1) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    val shown = TextUtils.ellipsize(s.label, android.text.TextPaint(p), cw - context.dp(14f), TextUtils.TruncateAt.END).toString()
                    val fm = p.fontMetrics
                    c.drawText(shown, cx, cy - (fm.ascent + fm.descent) / 2, p)
                }
                if (i > 0) {
                    p.color = theme.divider
                    c.drawRect(l, context.dp(10f), l + 1f, height - context.dp(10f), p)
                }
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = hit(e.x); invalidate() }
            MotionEvent.ACTION_MOVE -> { if (hit(e.x) != pressed) { pressed = -2; invalidate() } }
            MotionEvent.ACTION_UP -> {
                val h = hit(e.x)
                val was = pressed
                pressed = -2
                invalidate()
                if (was == h) {
                    if (h == -1) listener?.onToggle()
                    else if (toolsMode) listener?.onTool(h)
                    else if (slots[h] != null) listener?.onSlot(h)
                }
            }
            MotionEvent.ACTION_CANCEL -> { pressed = -2; invalidate() }
        }
        return true
    }
}
