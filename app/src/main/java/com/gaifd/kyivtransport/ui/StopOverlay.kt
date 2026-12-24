package com.gaifd.kyivtransport.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.graphics.RectF
import android.view.MotionEvent
import com.gaifd.kyivtransport.data.Stop
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

/**
 * Остановки. Издалека не рисуем (их тысячи), ближе — точки, ещё ближе — кружки с подписями.
 * Подписи не налезают друг на друга; у двух сторон улицы одно имя пишем один раз.
 */
class StopOverlay(mapView: MapView, private val onTap: (Stop?) -> Unit) : Overlay() {
    var stops: List<Stop> = emptyList()
    var selected: Stop? = null
    /** Показан маршрут: чужие остановки прячем, свои рисует RouteOverlay, но нажимать на них можно. */
    var only: Set<Stop>? = null
    var light = true

    private val dens = mapView.context.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val letter = mapPaint(mapView.context, 800).apply { textAlign = Paint.Align.CENTER }
    private val label = MapLabel(mapView.context)
    private val pt = Point()
    private val geo = GeoPoint(0.0, 0.0)
    private val taken = ArrayList<RectF>()

    private val hits = ArrayList<Stop>()
    private var hitX = FloatArray(256)
    private var hitY = FloatArray(256)

    override fun draw(c: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        hits.clear()
        val zoom = mapView.zoomLevelDouble
        val route = only
        if (route != null || zoom >= DOTS) {
            val proj = mapView.projection
            val box = mapView.boundingBox
            val dLat = (box.latNorth - box.latSouth) * 0.05
            val dLon = (box.lonEast - box.lonWest) * 0.05
            for (s in route ?: stops) {
                if (s.lat < box.latSouth - dLat || s.lat > box.latNorth + dLat || s.lon < box.lonWest - dLon || s.lon > box.lonEast + dLon) continue
                geo.setCoords(s.lat, s.lon)
                proj.toPixels(geo, pt)
                val n = hits.size
                if (n == hitX.size) { hitX = hitX.copyOf(n * 2); hitY = hitY.copyOf(n * 2) }
                hitX[n] = pt.x.toFloat(); hitY[n] = pt.y.toFloat()
                hits.add(s)
            }
            if (route == null) {
                val r = (if (zoom >= NAMES) 6f else if (zoom >= DOTS + 1) 4.5f else 3f) * dens
                fill.color = if (light) 0xFFFFFFFF.toInt() else 0xFF161B24.toInt()
                stroke.color = if (light) 0xFF39455A.toInt() else 0xFFC3CEDE.toInt()
                stroke.strokeWidth = (if (zoom >= NAMES) 2.5f else 1.75f) * dens
                for (i in hits.indices) {
                    if (hits[i].metro) { station(c, hits[i], hitX[i], hitY[i]); continue }
                    c.drawCircle(hitX[i], hitY[i], r, fill)
                    c.drawCircle(hitX[i], hitY[i], r, stroke)
                }
                if (zoom >= NAMES) {
                    taken.clear()
                    val names = HashSet<String>()
                    for (i in hits.indices) {
                        if (hits[i] === selected || !names.add(hits[i].name)) continue
                        label.draw(c, hits[i].name, hitX[i] + r + 5 * dens, hitY[i], light, taken)
                    }
                }
            }
        }
        selected?.let { s ->
            geo.setCoords(s.lat, s.lon)
            mapView.projection.toPixels(geo, pt)
            val x = pt.x.toFloat()
            val y = pt.y.toFloat()
            fill.color = 0xFF141A24.toInt()
            c.drawCircle(x, y, 13 * dens, fill)
            fill.color = 0xFFFFC933.toInt()
            c.drawCircle(x, y, 10.5f * dens, fill)
            fill.color = 0xFF141A24.toInt()
            c.drawCircle(x, y, 4f * dens, fill)
            label.draw(c, s.name, x + 18 * dens, y, light, null)
        }
    }

    private fun station(c: Canvas, s: Stop, x: Float, y: Float) {
        val r = 10 * dens
        letter.color = if (light) 0xFFFFFFFF.toInt() else 0xFF161B24.toInt()
        c.drawCircle(x, y, r + 2 * dens, letter)
        letter.color = s.serves.firstOrNull()?.route?.let { it.kind.colorOf(it.number) } ?: 0xFF3A4454.toInt()
        c.drawCircle(x, y, r, letter)
        letter.color = 0xFFFFFFFF.toInt()
        letter.textSize = 12.5f * dens
        c.drawText("М", x, y - (letter.descent() + letter.ascent()) / 2, letter)
    }

    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        var best = -1
        var bestD = 28 * dens * 28 * dens
        for (i in hits.indices) {
            val dx = hitX[i] - e.x
            val dy = hitY[i] - e.y
            val d = dx * dx + dy * dy
            if (d < bestD) { bestD = d; best = i }
        }
        onTap(hits.getOrNull(best))
        return best >= 0
    }

    companion object {
        const val DOTS = 14.3
        const val NAMES = 16.3
    }
}
