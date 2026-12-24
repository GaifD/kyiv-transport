package com.gaifd.kyivtransport.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import com.gaifd.kyivtransport.data.Kind
import com.gaifd.kyivtransport.data.Vehicle
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

/**
 * Все машины одним слоем: рисуем прямо на холсте карты — сотни маркеров-объектов тормозили бы.
 * Издалека — цветные точки, ближе — «таблетки» с номером маршрута и носиком по курсу.
 * Когда приходят новые координаты, машина плавно переезжает, а не прыгает.
 */
class VehicleOverlay(private val mapView: MapView, private val onTap: (Vehicle) -> Unit) : Overlay() {
    private class Move(val fromLat: Double, val fromLon: Double, val start: Long)

    var vehicles: List<Vehicle> = emptyList()
        set(value) {
            if (value === field) return
            val now = SystemClock.uptimeMillis()
            val old = field.associateBy { it.id }
            val next = HashMap<String, Move>()
            for (v in value) {
                val o = old[v.id] ?: continue
                if (o.lat != v.lat || o.lon != v.lon) {
                    val (la, lo) = place(o, now)
                    next[v.id] = Move(la, lo, now)
                } else moves[v.id]?.let { next[v.id] = it }
            }
            moves = next
            field = value
        }
    var selectedId: String? = null
    var light = true
    /** Свой цвет у выбранных маршрутов: ключ маршрута → цвет. */
    var colors: Map<String, Int> = emptyMap()

    private var moves: Map<String, Move> = emptyMap()
    private val dens = mapView.context.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = mapPaint(mapView.context, 800).apply { textAlign = Paint.Align.CENTER }
    private val pt = Point()
    private val geo = GeoPoint(0.0, 0.0)
    private val rect = RectF()
    private val nose = Path()

    // Где что нарисовали — чтобы понять, по какой машине нажали.
    private val hits = ArrayList<Vehicle>()
    private var hitX = FloatArray(256)
    private var hitY = FloatArray(256)

    private fun place(v: Vehicle, now: Long): Pair<Double, Double> {
        val m = moves[v.id] ?: return v.lat to v.lon
        val t = ((now - m.start) / MOVE_MS).coerceIn(0f, 1f)
        val k = 1 - (1 - t) * (1 - t) * (1 - t)
        return (m.fromLat + (v.lat - m.fromLat) * k) to (m.fromLon + (v.lon - m.fromLon) * k)
    }

    override fun draw(c: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val proj = mapView.projection
        val zoom = mapView.zoomLevelDouble
        val nowSec = System.currentTimeMillis() / 1000
        val now = SystemClock.uptimeMillis()
        // Мало машин (выбран маршрут) — номера видны и издалека.
        val labels = zoom >= 13.5 || vehicles.size <= 40 && !(vehicles.isNotEmpty() && vehicles[0].kind == Kind.METRO && zoom < 12)
        val margin = 40 * dens
        hits.clear()
        var chosen: Vehicle? = null
        fun one(v: Vehicle, sel: Boolean) {
            val (la, lo) = place(v, now)
            geo.setCoords(la, lo)
            proj.toPixels(geo, pt)
            var x = pt.x.toFloat()
            var y = pt.y.toFloat()
            val b = v.bearing
            if (v.kind == Kind.METRO && b != null) {
                // Туннели двух направлений на карте совпадают: разводим встречные поезда по своим сторонам.
                val side = (if (labels) 9f else 6f) * dens
                x += (Math.cos(Math.toRadians(b.toDouble())) * side).toFloat()
                y += (Math.sin(Math.toRadians(b.toDouble())) * side).toFloat()
            }
            if (x < -margin || y < -margin || x > c.width + margin || y > c.height + margin) return
            val n = hits.size
            if (n == hitX.size) { hitX = hitX.copyOf(n * 2); hitY = hitY.copyOf(n * 2) }
            hitX[n] = x; hitY[n] = y
            hits.add(v)
            val stale = v.kind != Kind.METRO && (v.ageSec(nowSec) ?: 0) > 300
            if (labels || sel) pill(c, v, x, y, sel, stale) else if (v.kind == Kind.METRO && b != null) arrow(c, v, x, y, b) else dot(c, v, x, y, stale)
        }
        for (v in vehicles) if (v.id == selectedId) chosen = v else one(v, false)
        chosen?.let { one(it, true) }
        if (moves.values.any { now - it.start < MOVE_MS }) mapView.postInvalidateOnAnimation()
    }

    private fun edge() = if (light) 0xFFFFFFFF.toInt() else 0xFF161B24.toInt()
    private fun body(v: Vehicle, stale: Boolean) = if (stale) 0xFF7A8594.toInt() else colors[v.routeKey] ?: v.kind.colorOf(v.route)

    private fun dot(c: Canvas, v: Vehicle, x: Float, y: Float, stale: Boolean) {
        fill.color = edge()
        c.drawCircle(x, y, 5.5f * dens, fill)
        fill.color = body(v, stale)
        c.drawCircle(x, y, 4 * dens, fill)
    }

    /** Поезд издалека: стрелка по ходу. */
    private fun arrow(c: Canvas, v: Vehicle, x: Float, y: Float, course: Float) {
        c.save()
        c.rotate(course, x, y)
        for (pass in 0..1) {
            fill.color = if (pass == 0) edge() else body(v, false)
            val k = (if (pass == 0) 7.6f else 5.4f) * dens
            nose.reset()
            nose.moveTo(x, y - k * 1.25f)
            nose.lineTo(x + k, y + k)
            nose.lineTo(x, y + k * 0.55f)
            nose.lineTo(x - k, y + k)
            nose.close()
            c.drawPath(nose, fill)
        }
        c.restore()
    }

    private fun pill(c: Canvas, v: Vehicle, x: Float, y: Float, sel: Boolean, stale: Boolean) {
        val k = (if (sel) 1.3f else 1f) * dens
        text.textSize = 12.5f * k
        val hh = 10.5f * k
        val hw = maxOf(hh, text.measureText(v.route) / 2 + 6 * k)
        val rim = (if (sel) 3f else 1.75f) * dens
        val rimColor = if (sel) 0xFFFFC933.toInt() else edge()
        val b = v.bearing
        // Рамка, потом заливка — у «таблетки» и носика общий контур.
        for (pass in 0..1) {
            fill.color = if (pass == 0) rimColor else body(v, stale)
            val e = if (pass == 0) rim else 0f
            if (b != null) {
                // Носик выходит из края «таблетки» в сторону движения.
                val a = Math.toRadians(b.toDouble())
                val sx = Math.sin(a).toFloat()
                val sy = -Math.cos(a).toFloat()
                val reach = minOf(
                    if (sx == 0f) Float.MAX_VALUE else (hw - hh) / Math.abs(sx),
                    if (sy == 0f) Float.MAX_VALUE else hh / Math.abs(sy),
                ).coerceAtMost(hw - hh)
                val cx = x + sx * reach
                val cy = y
                val tip = hh + 6.5f * k + e * 1.4f
                val half = 6.5f * k + e
                nose.reset()
                nose.moveTo(cx + sx * tip, cy + sy * tip)
                nose.lineTo(cx + sx * hh * 0.6f - sy * half, cy + sy * hh * 0.6f + sx * half)
                nose.lineTo(cx + sx * hh * 0.6f + sy * half, cy + sy * hh * 0.6f - sx * half)
                nose.close()
                c.drawPath(nose, fill)
            }
            rect.set(x - hw - e, y - hh - e, x + hw + e, y + hh + e)
            c.drawRoundRect(rect, hh + e, hh + e, fill)
        }
        text.color = 0xFFFFFFFF.toInt()
        c.drawText(v.route, x, y - (text.descent() + text.ascent()) / 2, text)
    }

    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        var best = -1
        var bestD = 20 * dens * 20 * dens
        for (i in hits.indices) {
            val dx = hitX[i] - e.x
            val dy = hitY[i] - e.y
            val d = dx * dx + dy * dy
            if (d <= bestD) { bestD = d; best = i }
        }
        if (best < 0) return false
        onTap(hits[best])
        return true
    }

    private companion object {
        const val MOVE_MS = 1200f
    }
}
