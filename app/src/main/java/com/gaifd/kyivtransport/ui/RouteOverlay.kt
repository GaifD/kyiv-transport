package com.gaifd.kyivtransport.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import com.gaifd.kyivtransport.data.RouteLine
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot

/**
 * Линия маршрута под машинами: цвет вида транспорта, шевроны по ходу движения, остановки с названиями.
 * У выбранной машины уже пройденная часть линии бледнее.
 */
class RouteOverlay(mapView: MapView) : Overlay() {
    class Item(
        val line: RouteLine, val color: Int, val passed: Double? = null,
        /** Линия метро целиком: без стрелок, поезда по ней идут в обе стороны. */
        val twoWay: Boolean = false,
    )

    var items: List<Item> = emptyList()
    var light = true

    private val dens = mapView.context.resources.displayMetrics.density
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = MapLabel(mapView.context)
    private val pt = Point()
    private val geo = GeoPoint(0.0, 0.0)
    private val chevron = Path()
    private val taken = ArrayList<RectF>()

    override fun draw(c: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow || items.isEmpty()) return
        val proj = mapView.projection
        val w = 6 * dens
        for (it in items) {
            val n = it.line.lat.size
            val xs = FloatArray(n)
            val ys = FloatArray(n)
            for (i in 0 until n) {
                geo.setCoords(it.line.lat[i], it.line.lon[i])
                proj.toPixels(geo, pt)
                xs[i] = pt.x.toFloat(); ys[i] = pt.y.toFloat()
            }
            val split = it.passed?.let { m -> it.line.position(m) } ?: 0.0
            val k = floor(split).toInt().coerceIn(0, n - 2)
            val t = (split - k).toFloat()
            val px = xs[k] + (xs[k + 1] - xs[k]) * t
            val py = ys[k] + (ys[k + 1] - ys[k]) * t
            if (it.passed != null) {
                val before = Path().apply {
                    moveTo(xs[0], ys[0])
                    for (i in 1..k) lineTo(xs[i], ys[i])
                    lineTo(px, py)
                }
                drawLine(c, before, if (light) 0xFFA9B2BF.toInt() else 0xFF566173.toInt(), w * 0.7f)
            }
            val ahead = Path().apply {
                moveTo(px, py)
                for (i in k + 1 until n) lineTo(xs[i], ys[i])
            }
            drawLine(c, ahead, it.color, w)
            if (!it.twoWay) drawChevrons(c, xs, ys, k, px, py, w)
        }
        taken.clear()
        for (it in items) drawStops(c, it, mapView)
    }

    private fun drawLine(c: Canvas, p: Path, color: Int, w: Float) {
        stroke.color = if (light) 0xFFFFFFFF.toInt() else 0xFF161B24.toInt()
        stroke.strokeWidth = w + 4 * dens
        c.drawPath(p, stroke)
        stroke.color = color
        stroke.strokeWidth = w
        c.drawPath(p, stroke)
    }

    /** Шевроны «>» вдоль линии каждые ~80 dp, по направлению движения. */
    private fun drawChevrons(c: Canvas, xs: FloatArray, ys: FloatArray, from: Int, sx: Float, sy: Float, w: Float) {
        val step = 80 * dens
        var acc = step / 2
        var ax = sx
        var ay = sy
        stroke.color = 0xFFFFFFFF.toInt()
        stroke.strokeWidth = 1.6f * dens
        val s = w * 0.36f
        for (i in from + 1 until xs.size) {
            val bx = xs[i]
            val by = ys[i]
            val seg = hypot(bx - ax, by - ay)
            var d = acc
            while (d < seg) {
                val x = ax + (bx - ax) * d / seg
                val y = ay + (by - ay) * d / seg
                if (x > -step && y > -step && x < c.width + step && y < c.height + step) {
                    c.save()
                    c.rotate(Math.toDegrees(atan2((by - ay).toDouble(), (bx - ax).toDouble())).toFloat(), x, y)
                    chevron.reset()
                    chevron.moveTo(x - s * 0.6f, y - s)
                    chevron.lineTo(x + s * 0.6f, y)
                    chevron.lineTo(x - s * 0.6f, y + s)
                    c.drawPath(chevron, stroke)
                    c.restore()
                }
                d += step
            }
            acc = d - seg
            ax = bx; ay = by
        }
    }

    private fun drawStops(c: Canvas, it: Item, mapView: MapView) {
        val stops = it.line.stops
        val zoom = mapView.zoomLevelDouble
        val r = (if (zoom >= 14) 5f else 3f) * dens
        // Сначала конечные — их подписи важнее остальных.
        val order = listOf(stops.lastIndex, 0) + (1 until stops.lastIndex)
        for (i in order) {
            val s = stops.getOrNull(i) ?: continue
            val end = i == 0 || i == stops.lastIndex
            if (!end && zoom < 12 && !it.twoWay) continue
            geo.setCoords(s.lat, s.lon)
            mapView.projection.toPixels(geo, pt)
            val x = pt.x.toFloat()
            val y = pt.y.toFloat()
            val past = it.passed != null && it.line.stopAt[i] < it.passed - 30
            val rr = if (end) r + 2 * dens else r
            fill.color = if (light) 0xFFFFFFFF.toInt() else 0xFF161B24.toInt()
            c.drawCircle(x, y, rr, fill)
            stroke.color = if (past) 0xFF8792A2.toInt() else it.color
            stroke.strokeWidth = 2.5f * dens
            c.drawCircle(x, y, rr, stroke)
            if (!past && (end || zoom >= if (it.twoWay) 12.5 else 14.3)) label.draw(c, s.name, x + rr + 5 * dens, y, light, taken, about = x)
        }
    }
}
