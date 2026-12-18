package com.iconosatuestilo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

enum class Shape { CIRCLE, SQUIRCLE, ROUNDED, SQUARE }

data class Style(
    var shape: Shape = Shape.SQUIRCLE,
    var cover: Boolean = true,
    var bg: Int = Color.TRANSPARENT,
    var padPercent: Int = 0
)

object IconRenderer {

    private fun shapePath(shape: Shape, s: Float): Path {
        val p = Path()
        when (shape) {
            Shape.CIRCLE -> p.addCircle(s / 2, s / 2, s / 2, Path.Direction.CW)
            Shape.SQUIRCLE -> {
                val a = s / 2
                val n = 5.0
                val steps = 180
                for (i in 0..steps) {
                    val t = i.toDouble() / steps * Math.PI * 2
                    val c = cos(t)
                    val sn = sin(t)
                    val x = a + a * sign(c) * abs(c).pow(2 / n)
                    val y = a + a * sign(sn) * abs(sn).pow(2 / n)
                    if (i == 0) p.moveTo(x.toFloat(), y.toFloat()) else p.lineTo(x.toFloat(), y.toFloat())
                }
                p.close()
            }
            Shape.ROUNDED -> {
                val r = s * 0.22f
                p.addRoundRect(RectF(0f, 0f, s, s), r, r, Path.Direction.CW)
            }
            Shape.SQUARE -> p.addRect(0f, 0f, s, s, Path.Direction.CW)
        }
        return p
    }

    /** Devuelve un ícono cuadrado de [size] px con la forma y el estilo pedidos. */
    fun render(src: Bitmap, size: Int, st: Style): Bitmap {
        val s = size.toFloat()
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)

        if (Color.alpha(st.bg) > 0) c.drawColor(st.bg)

        val pad = s * st.padPercent / 100f
        val box = s - 2 * pad
        val scale = if (st.cover) max(box / src.width, box / src.height) else min(box / src.width, box / src.height)
        val w = src.width * scale
        val h = src.height * scale
        val left = pad + (box - w) / 2
        val top = pad + (box - h) / 2

        c.save()
        if (st.cover) c.clipRect(pad, pad, pad + box, pad + box)
        val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        c.drawBitmap(src, null, RectF(left, top, left + w, top + h), imgPaint)
        c.restore()

        // Máscara con la forma: deja visible solo lo que cae dentro.
        val mask = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(mask).drawPath(shapePath(st.shape, s), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        val maskPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        c.drawBitmap(mask, 0f, 0f, maskPaint)
        mask.recycle()
        return out
    }
}
