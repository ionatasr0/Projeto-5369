package com.joojdevs.keys

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/** Ícones desenhados em código (sem arquivos de imagem), todos normalizados em [-0.5, 0.5] × s. */
object Icons {
    const val SHIFT = 1
    const val SHIFT_ON = 2
    const val CAPS = 3
    const val DELETE = 4
    const val ENTER = 5
    const val GLOBE = 6
    const val CLIPBOARD = 7
    const val TRANSLATE = 8
    const val EDIT = 9
    const val SETTINGS = 10
    const val CLOSE = 11
    const val TOOLS = 12
    const val BACK = 13
    const val SEARCH = 14
    const val SEND = 15
    const val NEXT = 16
    const val CHECK = 17
    const val PIN = 18
    const val PIN_ON = 19
    const val TRASH = 20
    const val EMOJI = 21
    const val HEIGHT = 22
    const val PALETTE = 23
    const val IMAGE = 24
    const val KEYBOARD = 25
    const val LOCK = 26
    const val INFO = 27
    const val SWIPE = 28
    const val SOUND = 29
    const val VIBRATE = 30
    const val NUMBERS = 31
    const val BALLOON = 32
    const val SPELL = 33
    const val SUGGEST = 34

    private val path = Path()
    private val rect = RectF()

    /** Texto curto no lugar de um desenho. Desenha grande e encolhe: letra com menos de 1 px de tamanho sai torta. */
    private fun label(c: Canvas, s: String, h: Float, p: Paint) {
        val size = p.textSize; val align = p.textAlign; val face = p.typeface
        p.style = Paint.Style.FILL; p.textAlign = Paint.Align.CENTER; p.textSize = 100f; p.typeface = android.graphics.Typeface.DEFAULT_BOLD
        c.save(); c.scale(h / 100f, h / 100f); c.drawText(s, 0f, 36f, p); c.restore()
        p.textSize = size; p.textAlign = align; p.typeface = face
    }

    /** [p] precisa ter cor definida; o estilo é ajustado aqui dentro e restaurado no fim. */
    fun draw(c: Canvas, kind: Int, cx: Float, cy: Float, s: Float, p: Paint) {
        val oldStyle = p.style
        val oldW = p.strokeWidth
        val oldCap = p.strokeCap
        val oldJoin = p.strokeJoin
        p.strokeWidth = s * 0.09f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        c.save()
        c.translate(cx, cy)
        c.scale(s, s)
        // Dentro do scale(s) a espessura é multiplicada; compensamos.
        p.strokeWidth = 0.09f
        when (kind) {
            SHIFT, SHIFT_ON, CAPS -> {
                val dy = if (kind == CAPS) -0.06f else 0f
                path.reset()
                path.moveTo(0f, -0.48f + dy); path.lineTo(0.48f, 0.04f + dy); path.lineTo(0.22f, 0.04f + dy)
                path.lineTo(0.22f, 0.36f + dy); path.lineTo(-0.22f, 0.36f + dy); path.lineTo(-0.22f, 0.04f + dy)
                path.lineTo(-0.48f, 0.04f + dy); path.close()
                p.style = if (kind == SHIFT) Paint.Style.STROKE else Paint.Style.FILL_AND_STROKE
                c.drawPath(path, p)
                if (kind == CAPS) { p.style = Paint.Style.STROKE; c.drawLine(-0.22f, 0.5f, 0.22f, 0.5f, p) }
            }
            DELETE -> {
                path.reset()
                path.moveTo(-0.52f, 0f); path.lineTo(-0.2f, -0.36f); path.lineTo(0.5f, -0.36f)
                path.lineTo(0.5f, 0.36f); path.lineTo(-0.2f, 0.36f); path.close()
                p.style = Paint.Style.STROKE
                c.drawPath(path, p)
                c.drawLine(0.0f, -0.14f, 0.28f, 0.14f, p); c.drawLine(0.28f, -0.14f, 0.0f, 0.14f, p)
            }
            ENTER -> {
                p.style = Paint.Style.STROKE
                path.reset(); path.moveTo(0.42f, -0.34f); path.lineTo(0.42f, 0.1f); path.lineTo(-0.4f, 0.1f)
                c.drawPath(path, p)
                path.reset(); path.moveTo(-0.1f, -0.2f); path.lineTo(-0.4f, 0.1f); path.lineTo(-0.1f, 0.4f)
                c.drawPath(path, p)
            }
            NEXT -> {
                p.style = Paint.Style.STROKE
                c.drawLine(-0.42f, 0f, 0.42f, 0f, p)
                path.reset(); path.moveTo(0.1f, -0.3f); path.lineTo(0.42f, 0f); path.lineTo(0.1f, 0.3f)
                c.drawPath(path, p)
            }
            CHECK -> {
                p.style = Paint.Style.STROKE
                path.reset(); path.moveTo(-0.4f, 0.02f); path.lineTo(-0.12f, 0.3f); path.lineTo(0.4f, -0.3f)
                c.drawPath(path, p)
            }
            SEARCH -> {
                p.style = Paint.Style.STROKE
                c.drawCircle(-0.08f, -0.08f, 0.3f, p)
                c.drawLine(0.14f, 0.14f, 0.44f, 0.44f, p)
            }
            SEND -> {
                p.style = Paint.Style.FILL_AND_STROKE
                path.reset(); path.moveTo(-0.46f, -0.38f); path.lineTo(0.5f, 0f); path.lineTo(-0.46f, 0.38f)
                path.lineTo(-0.3f, 0f); path.close()
                c.drawPath(path, p)
            }
            GLOBE -> {
                p.style = Paint.Style.STROKE
                c.drawCircle(0f, 0f, 0.44f, p)
                rect.set(-0.2f, -0.44f, 0.2f, 0.44f); c.drawOval(rect, p)
                c.drawLine(-0.44f, 0f, 0.44f, 0f, p)
            }
            CLIPBOARD -> {
                p.style = Paint.Style.STROKE
                rect.set(-0.34f, -0.36f, 0.34f, 0.46f); c.drawRoundRect(rect, 0.08f, 0.08f, p)
                rect.set(-0.16f, -0.46f, 0.16f, -0.28f); c.drawRoundRect(rect, 0.05f, 0.05f, p)
                c.drawLine(-0.16f, 0.0f, 0.16f, 0.0f, p); c.drawLine(-0.16f, 0.2f, 0.16f, 0.2f, p)
            }
            TRANSLATE -> {
                p.style = Paint.Style.STROKE
                rect.set(-0.5f, -0.46f, 0.1f, 0.14f); c.drawRoundRect(rect, 0.08f, 0.08f, p)
                rect.set(-0.1f, -0.14f, 0.5f, 0.46f); c.drawRoundRect(rect, 0.08f, 0.08f, p)
                val old = p.textSize; val oldStyleT = p.style; val oldAlign = p.textAlign
                p.style = Paint.Style.FILL; p.textAlign = Paint.Align.CENTER; p.textSize = 0.34f
                c.drawText("A", -0.2f, 0.0f, p)
                c.drawText("文", 0.2f, 0.34f, p)
                p.textSize = old; p.style = oldStyleT; p.textAlign = oldAlign
            }
            EDIT -> {
                p.style = Paint.Style.STROKE
                c.drawLine(0f, -0.4f, 0f, 0.4f, p)
                c.drawLine(-0.13f, -0.4f, 0.13f, -0.4f, p); c.drawLine(-0.13f, 0.4f, 0.13f, 0.4f, p)
                path.reset(); path.moveTo(-0.3f, -0.12f); path.lineTo(-0.46f, 0f); path.lineTo(-0.3f, 0.12f); c.drawPath(path, p)
                path.reset(); path.moveTo(0.3f, -0.12f); path.lineTo(0.46f, 0f); path.lineTo(0.3f, 0.12f); c.drawPath(path, p)
            }
            SETTINGS -> {
                p.style = Paint.Style.STROKE
                c.drawLine(-0.44f, -0.3f, 0.44f, -0.3f, p); c.drawLine(-0.44f, 0f, 0.44f, 0f, p); c.drawLine(-0.44f, 0.3f, 0.44f, 0.3f, p)
                p.style = Paint.Style.FILL
                c.drawCircle(-0.16f, -0.3f, 0.1f, p); c.drawCircle(0.2f, 0f, 0.1f, p); c.drawCircle(-0.04f, 0.3f, 0.1f, p)
            }
            CLOSE -> {
                p.style = Paint.Style.STROKE
                c.drawLine(-0.3f, -0.3f, 0.3f, 0.3f, p); c.drawLine(0.3f, -0.3f, -0.3f, 0.3f, p)
            }
            TOOLS -> {
                p.style = Paint.Style.FILL
                for (ix in 0..1) for (iy in 0..1) {
                    rect.set(-0.4f + ix * 0.4f, -0.4f + iy * 0.4f, -0.04f + ix * 0.4f, -0.04f + iy * 0.4f)
                    c.drawRoundRect(rect, 0.08f, 0.08f, p)
                }
            }
            BACK -> {
                p.style = Paint.Style.STROKE
                path.reset(); path.moveTo(0.18f, -0.36f); path.lineTo(-0.2f, 0f); path.lineTo(0.18f, 0.36f)
                c.drawPath(path, p)
            }
            PIN, PIN_ON -> {
                p.style = if (kind == PIN_ON) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
                c.drawCircle(0f, -0.14f, 0.24f, p)
                p.style = Paint.Style.STROKE
                c.drawLine(0f, 0.1f, 0f, 0.48f, p)
            }
            EMOJI -> {
                p.style = Paint.Style.STROKE
                c.drawCircle(0f, 0f, 0.44f, p)
                rect.set(-0.24f, -0.18f, 0.24f, 0.26f); c.drawArc(rect, 25f, 130f, false, p)
                p.style = Paint.Style.FILL
                c.drawCircle(-0.15f, -0.12f, 0.045f, p); c.drawCircle(0.15f, -0.12f, 0.045f, p)
            }
            HEIGHT -> {
                p.style = Paint.Style.STROKE
                c.drawLine(0f, -0.42f, 0f, 0.42f, p)
                path.reset(); path.moveTo(-0.2f, -0.24f); path.lineTo(0f, -0.44f); path.lineTo(0.2f, -0.24f); c.drawPath(path, p)
                path.reset(); path.moveTo(-0.2f, 0.24f); path.lineTo(0f, 0.44f); path.lineTo(0.2f, 0.24f); c.drawPath(path, p)
            }
            PALETTE -> {
                p.style = Paint.Style.STROKE
                c.drawCircle(0f, 0f, 0.44f, p)
                p.style = Paint.Style.FILL
                c.drawCircle(-0.2f, -0.06f, 0.07f, p); c.drawCircle(0f, -0.22f, 0.07f, p); c.drawCircle(0.2f, -0.06f, 0.07f, p); c.drawCircle(0.1f, 0.2f, 0.11f, p)
            }
            IMAGE -> {
                p.style = Paint.Style.STROKE
                rect.set(-0.44f, -0.36f, 0.44f, 0.36f); c.drawRoundRect(rect, 0.1f, 0.1f, p)
                path.reset(); path.moveTo(-0.42f, 0.22f); path.lineTo(-0.12f, -0.06f); path.lineTo(0.1f, 0.14f); path.lineTo(0.22f, 0.04f); path.lineTo(0.42f, 0.22f)
                c.drawPath(path, p)
                p.style = Paint.Style.FILL; c.drawCircle(0.2f, -0.16f, 0.07f, p)
            }
            KEYBOARD -> {
                p.style = Paint.Style.STROKE
                rect.set(-0.48f, -0.32f, 0.48f, 0.32f); c.drawRoundRect(rect, 0.1f, 0.1f, p)
                c.drawLine(-0.18f, 0.14f, 0.18f, 0.14f, p)
                p.style = Paint.Style.FILL
                for (i in -1..1) c.drawCircle(i * 0.24f, -0.1f, 0.055f, p)
            }
            LOCK -> {
                p.style = Paint.Style.STROKE
                rect.set(-0.32f, -0.06f, 0.32f, 0.44f); c.drawRoundRect(rect, 0.08f, 0.08f, p)
                rect.set(-0.2f, -0.44f, 0.2f, 0.04f); c.drawArc(rect, 180f, 180f, false, p)
                c.drawLine(-0.2f, -0.2f, -0.2f, -0.06f, p); c.drawLine(0.2f, -0.2f, 0.2f, -0.06f, p)
            }
            INFO -> {
                p.style = Paint.Style.STROKE
                c.drawCircle(0f, 0f, 0.44f, p)
                c.drawLine(0f, -0.02f, 0f, 0.22f, p)
                p.style = Paint.Style.FILL; c.drawCircle(0f, -0.2f, 0.06f, p)
            }
            SOUND -> {
                p.style = Paint.Style.STROKE
                path.reset(); path.moveTo(-0.44f, -0.14f); path.lineTo(-0.24f, -0.14f); path.lineTo(0.02f, -0.36f); path.lineTo(0.02f, 0.36f)
                path.lineTo(-0.24f, 0.14f); path.lineTo(-0.44f, 0.14f); path.close(); c.drawPath(path, p)
                rect.set(-0.12f, -0.2f, 0.26f, 0.2f); c.drawArc(rect, -50f, 100f, false, p)
                rect.set(-0.2f, -0.36f, 0.46f, 0.36f); c.drawArc(rect, -50f, 100f, false, p)
            }
            VIBRATE -> {
                p.style = Paint.Style.STROKE
                rect.set(-0.2f, -0.42f, 0.2f, 0.42f); c.drawRoundRect(rect, 0.08f, 0.08f, p)
                c.drawLine(-0.36f, -0.2f, -0.36f, 0.2f, p); c.drawLine(0.36f, -0.2f, 0.36f, 0.2f, p)
                c.drawLine(-0.5f, -0.1f, -0.5f, 0.1f, p); c.drawLine(0.5f, -0.1f, 0.5f, 0.1f, p)
            }
            NUMBERS -> label(c, "123", 0.52f, p)
            BALLOON -> {
                p.style = Paint.Style.STROKE
                path.reset(); path.moveTo(-0.34f, -0.46f); path.lineTo(0.34f, -0.46f); path.lineTo(0.34f, 0.02f); path.lineTo(0.16f, 0.16f)
                path.lineTo(0.16f, 0.46f); path.lineTo(-0.16f, 0.46f); path.lineTo(-0.16f, 0.16f); path.lineTo(-0.34f, 0.02f); path.close()
                c.drawPath(path, p)
            }
            SPELL -> {
                c.save(); c.translate(0f, -0.16f); label(c, "Abc", 0.46f, p); c.restore()
                p.style = Paint.Style.STROKE
                path.reset(); path.moveTo(-0.2f, 0.28f); path.lineTo(-0.04f, 0.44f); path.lineTo(0.28f, 0.14f); c.drawPath(path, p)
            }
            SUGGEST -> {
                p.style = Paint.Style.STROKE
                rect.set(-0.5f, -0.22f, 0.5f, 0.22f); c.drawRoundRect(rect, 0.1f, 0.1f, p)
                c.drawLine(-0.16f, -0.1f, -0.16f, 0.1f, p); c.drawLine(0.16f, -0.1f, 0.16f, 0.1f, p)
            }
            SWIPE -> {
                p.style = Paint.Style.STROKE
                path.reset(); path.moveTo(-0.42f, 0.22f); path.cubicTo(-0.24f, -0.5f, 0f, -0.36f, 0f, 0f); path.cubicTo(0f, 0.36f, 0.24f, 0.4f, 0.42f, -0.24f)
                c.drawPath(path, p)
                p.style = Paint.Style.FILL; c.drawCircle(0.42f, -0.24f, 0.09f, p)
            }
            TRASH -> {
                p.style = Paint.Style.STROKE
                rect.set(-0.28f, -0.18f, 0.28f, 0.46f); c.drawRoundRect(rect, 0.06f, 0.06f, p)
                c.drawLine(-0.4f, -0.28f, 0.4f, -0.28f, p)
                path.reset(); path.moveTo(-0.11f, -0.28f); path.lineTo(-0.11f, -0.44f); path.lineTo(0.11f, -0.44f); path.lineTo(0.11f, -0.28f)
                c.drawPath(path, p)
            }
        }
        c.restore()
        p.style = oldStyle
        p.strokeWidth = oldW
        p.strokeCap = oldCap
        p.strokeJoin = oldJoin
    }
}
