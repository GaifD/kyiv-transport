package com.gaifd.kyivtransport.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.gaifd.kyivtransport.R
import com.gaifd.kyivtransport.data.RouteLine
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot

/**
 * Линии маршрутов под машинами: цвет вида транспорта, «шевроны» по направлению движения, остановки.
 * У выбранной машины уже пройденная часть линии бледнее.
 */
class RouteOverlay(mapView: MapView) : Overlay() {
    class Item(val line: RouteLine, val color: Int, val primary: Boolean, val passedPos: Double? = null)

    var items: List<Item> = emptyList()
    var light: Boolean = false

    private val dens = mapView.context.resources.displayMetrics.density
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = try { ResourcesCompat.getFont(mapView.context, R.font.manrope) } catch (_: Exception) { null } ?: Typeface.DEFAULT
    }
    private val halo = Paint(text).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val pt = Point()
    private val chevron = Path()

    override fun draw(c: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow || items.isEmpty()) return
        val proj = mapView.projection
        val zoom = mapView.zoomLevelDouble
        // Сначала второстепенные, потом главная — поверх.
        for (it in items.sortedBy { it.primary }) {
            val n = it.line.lat.size
            val xs = FloatArray(n)
            val ys = FloatArray(n)
            for (i in 0 until n) {
                proj.toPixels(GeoPoint(it.line.lat[i], it.line.lon[i]), pt)
                xs[i] = pt.x.toFloat(); ys[i] = pt.y.toFloat()
            }
            val w = (if (it.primary) 6f else 4.5f) * dens
            val passed = it.passedPos
            if (passed != null) {
                val (px, py) = pointAt(xs, ys, passed)
                val iSplit = floor(passed).toInt().coerceIn(0, n - 1)
                // пройденное: от начала до машины
                val before = pathOf(xs, ys, 0, iSplit, endX = px, endY = py)
                drawLine(c, before, it.color, w, alpha = 80)
                val after = pathOf(xs, ys, iSplit + 1, n - 1, startX = px, startY = py)
                drawLine(c, after, it.color, w, alpha = 255)
                drawChevrons(c, xs, ys, startPos = passed, w = w)
            } else {
                drawLine(c, pathOf(xs, ys, 0, n - 1), it.color, w, alpha = if (it.primary) 255 else 200)
                drawChevrons(c, xs, ys, startPos = 0.0, w = w)
            }
            if (zoom >= 13.5 || it.primary) drawStops(c, it, proj, zoom)
        }
    }

    private fun pathOf(xs: FloatArray, ys: FloatArray, from: Int, to: Int, startX: Float? = null, startY: Float? = null, endX: Float? = null, endY: Float? = null): Path {
        val p = Path()
        var first = true
        if (startX != null && startY != null) { p.moveTo(startX, startY); first = false }
        for (i in from..to) {
            if (i < 0 || i >= xs.size) continue
            if (first) { p.moveTo(xs[i], ys[i]); first = false } else p.lineTo(xs[i], ys[i])
        }
        if (endX != null && endY != null) { if (first) p.moveTo(endX, endY) else p.lineTo(endX, endY) }
        return p
    }

    private fun pointAt(xs: FloatArray, ys: FloatArray, pos: Double): Pair<Float, Float> {
        val i = floor(pos).toInt().coerceIn(0, xs.size - 2)
        val t = (pos - i).toFloat().coerceIn(0f, 1f)
        return (xs[i] + (xs[i + 1] - xs[i]) * t) to (ys[i] + (ys[i + 1] - ys[i]) * t)
    }

    private fun drawLine(c: Canvas, p: Path, color: Int, w: Float, alpha: Int) {
        stroke.color = if (light) 0xFFFFFFFF.toInt() else 0xFF0A0E11.toInt()
        stroke.alpha = (alpha * 0.9f).toInt()
        stroke.strokeWidth = w + 3.5f * dens
        c.drawPath(p, stroke)
        stroke.color = color
        stroke.alpha = alpha
        stroke.strokeWidth = w
        c.drawPath(p, stroke)
    }

    /** Шевроны «>» вдоль линии каждые ~70 dp, по направлению движения. */
    private fun drawChevrons(c: Canvas, xs: FloatArray, ys: FloatArray, startPos: Double, w: Float) {
        val step = 70f * dens
        var acc = step * 0.5f
        val i0 = floor(startPos).toInt().coerceIn(0, xs.size - 2)
        val (sx, sy) = pointAt(xs, ys, startPos)
        var ax = sx
        var ay = sy
        stroke.color = 0xFFFFFFFF.toInt()
        stroke.alpha = 235
        stroke.strokeWidth = 1.8f * dens
        val s = w * 0.42f
        for (i in i0 + 1 until xs.size) {
            val bx = xs[i]
            val by = ys[i]
            val seg = hypot(bx - ax, by - ay)
            var d = acc
            while (d < seg) {
                val t = d / seg
                val x = ax + (bx - ax) * t
                val y = ay + (by - ay) * t
                val ang = Math.toDegrees(atan2((by - ay).toDouble(), (bx - ax).toDouble())).toFloat()
                c.save()
                c.rotate(ang, x, y)
                chevron.reset()
                chevron.moveTo(x - s * 0.6f, y - s)
                chevron.lineTo(x + s * 0.6f, y)
                chevron.lineTo(x - s * 0.6f, y + s)
                c.drawPath(chevron, stroke)
                c.restore()
                d += step
            }
            acc = d - seg
            ax = bx; ay = by
        }
    }

    private fun drawStops(c: Canvas, it: Item, proj: org.osmdroid.views.Projection, zoom: Double) {
        val stops = it.line.stops
        if (stops.isEmpty()) return
        val r = (if (it.primary) 4.5f else 3.5f) * dens
        val names = zoom >= 15.5 && it.primary
        text.textSize = 11.5f * dens
        halo.textSize = text.textSize
        halo.strokeWidth = 3.5f * dens
        halo.color = if (light) 0xFFFFFFFF.toInt() else 0xFF0A0E11.toInt()
        text.color = if (light) 0xFF0E1417.toInt() else 0xFFE9F2F3.toInt()
        val passed = it.passedPos
        for ((i, s) in stops.withIndex()) {
            proj.toPixels(GeoPoint(s.lat, s.lon), pt)
            val x = pt.x.toFloat()
            val y = pt.y.toFloat()
            val past = passed != null && i < it.line.stopPos.size && it.line.stopPos[i] < passed - 0.15
            val a = if (past) 110 else 255
            fill.color = if (light) 0xFFFFFFFF.toInt() else 0xFF0A0E11.toInt(); fill.alpha = a
            c.drawCircle(x, y, r, fill)
            stroke.color = it.color; stroke.alpha = a; stroke.strokeWidth = 2.5f * dens
            c.drawCircle(x, y, r, stroke)
            val terminal = i == stops.lastIndex
            if ((names && !past) || (terminal && it.primary && zoom >= 12.5)) {
                val label = s.name
                c.drawText(label, x + r + 5 * dens, y + text.textSize * 0.35f, halo)
                c.drawText(label, x + r + 5 * dens, y + text.textSize * 0.35f, text)
            }
        }
    }
}
