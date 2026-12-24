package com.gaifd.kyivtransport.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.gaifd.kyivtransport.R

/** Manrope для рисования на холсте карты, нужной жирности. */
fun mapPaint(ctx: Context, weight: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = ResourcesCompat.getFont(ctx, R.font.manrope) ?: Typeface.DEFAULT
    fontVariationSettings = "'wght' $weight"
}

/** Подпись на карте с обводкой в цвет фона. */
class MapLabel(ctx: Context) {
    private val dens = ctx.resources.displayMetrics.density
    private val text = mapPaint(ctx, 700).apply { textSize = 12 * dens }
    private val halo = mapPaint(ctx, 700).apply {
        textSize = 12 * dens
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 4 * dens
    }

    /** Рисует слева направо от x, а если не влезает на экран — слева от точки about; taken — уже занятые места: если подпись их задевает, пропускаем. */
    fun draw(c: Canvas, s: String, from: Float, y: Float, light: Boolean, taken: MutableList<RectF>?, about: Float = from) {
        val shown = if (s.length > 34) s.take(32).trimEnd() + "…" else s
        val w = text.measureText(shown)
        val x = if (about < from && from + w > c.width) 2 * about - from - w else from
        if (taken != null) {
            val r = RectF(x, y - 9 * dens, x + w, y + 9 * dens)
            if (taken.any { RectF.intersects(it, r) }) return
            taken.add(r)
        }
        val base = y - (text.ascent() + text.descent()) / 2
        halo.color = if (light) 0xE6FFFFFF.toInt() else 0xE6161B24.toInt()
        text.color = if (light) 0xFF141A24.toInt() else 0xFFF0F3F8.toInt()
        c.drawText(shown, x, base, halo)
        c.drawText(shown, x, base, text)
    }
}
