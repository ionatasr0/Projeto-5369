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
 * Barra acima das teclas. Dois modos:
 *  - sugestões: botão de ferramentas + 3 sugestões
 *  - ferramentas: emojis, tradução, área de transferência, edição de texto e ajustes (ícones em círculos, como na Samsung)
 * Em paisagem mostra sempre as ferramentas.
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
        const val TOOL_SETTINGS = 4
    }

    var listener: Listener? = null
    var theme = KbTheme(false)
        set(v) { field = v; invalidate() }

    /** false = sugestões, true = ferramentas (em paisagem é sempre ferramentas) */
    var toolsMode = false
        set(v) { field = v; pressed = -2; invalidate() }

    var landscape = false
        set(v) { field = v; requestLayout(); invalidate() }

    /** Margem lateral (alinha com o teclado centralizado da paisagem) */
    var sideInset = 0f
        set(v) { field = v; invalidate() }

    /** Ferramenta com painel aberto (-1 = nenhuma) */
    var activeTool = -1
        set(v) { field = v; invalidate() }

    private val tools get() = landscape || toolsMode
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
        setMeasuredDimension(MeasureSpec.getSize(w), context.dpi(if (landscape) 40f else 46f))
    }

    private fun cellCount() = if (tools) 5 else 3
    private fun x0() = sideInset + (if (landscape) 0f else btnW)
    private fun x1() = width - sideInset

    private fun hit(x: Float): Int {
        if (!landscape && x < sideInset + btnW) return -1
        val cw = (x1() - x0()) / cellCount()
        return ((x - x0()) / cw).toInt().coerceIn(0, cellCount() - 1)
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(theme.bg)
        val cy = height / 2f
        if (!landscape) {
            val bx = sideInset + btnW / 2 - context.dp(1f)
            p.style = Paint.Style.FILL
            p.color = if (pressed == -1) theme.fnPressed else theme.fn
            r.set(bx - context.dp(16f), cy - context.dp(14f), bx + context.dp(16f), cy + context.dp(14f))
            c.drawRoundRect(r, context.dp(8f), context.dp(8f), p)
            p.color = theme.hint
            Icons.draw(c, if (toolsMode) Icons.BACK else Icons.TOOLS, bx, cy, context.dp(16f), p)
        }

        val cw = (x1() - x0()) / cellCount()
        for (i in 0 until cellCount()) {
            val l = x0() + i * cw
            val cx = l + cw / 2
            if (tools) {
                val active = i == activeTool
                p.style = Paint.Style.FILL
                p.color = if (pressed == i) theme.fnPressed else if (active) (theme.accent and 0x00FFFFFF) or 0x33000000 else theme.fn
                c.drawCircle(cx, cy, context.dp(if (landscape) 15f else 18f), p)
                p.color = if (active) theme.accent else theme.text
                val kind = when (i) {
                    TOOL_EMOJI -> Icons.EMOJI; TOOL_TRANSLATE -> Icons.TRANSLATE; TOOL_CLIPBOARD -> Icons.CLIPBOARD
                    TOOL_EDIT -> Icons.EDIT; else -> Icons.SETTINGS
                }
                Icons.draw(c, kind, cx, cy, context.dp(if (landscape) 17f else 20f), p)
            } else {
                if (pressed == i) {
                    p.style = Paint.Style.FILL
                    p.color = theme.fnPressed
                    r.set(l + context.dp(3f), context.dp(5f), l + cw - context.dp(3f), height - context.dp(5f))
                    c.drawRoundRect(r, context.dp(10f), context.dp(10f), p)
                }
                val s = slots[i]
                if (s != null) {
                    p.style = Paint.Style.FILL
                    p.color = if (i == 1 && !s.literal) theme.accent else theme.text
                    p.textSize = context.sp(18f)
                    p.typeface = if (s.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    val shown = TextUtils.ellipsize(s.label, TextPaint(p), cw - context.dp(14f), TextUtils.TruncateAt.END).toString()
                    val fm = p.fontMetrics
                    c.drawText(shown, cx, cy - (fm.ascent + fm.descent) / 2, p)
                    p.typeface = Typeface.DEFAULT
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
                    else if (tools) listener?.onTool(h)
                    else if (slots[h] != null) listener?.onSlot(h)
                }
            }
            MotionEvent.ACTION_CANCEL -> { pressed = -2; invalidate() }
        }
        return true
    }
}
