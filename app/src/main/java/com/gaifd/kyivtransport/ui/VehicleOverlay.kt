package com.gaifd.kyivtransport.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import androidx.core.content.res.ResourcesCompat
import com.gaifd.kyivtransport.R
import com.gaifd.kyivtransport.data.Vehicle
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

/**
 * Все машины одним слоем: рисуем прямо на холсте карты — сотни маркеров-объектов тормозили бы.
 * Издалека — цветные точки, ближе — «таблетки» с номером маршрута и стрелкой направления.
 */
class VehicleOverlay(mapView: MapView, private val onTap: (Vehicle?) -> Unit) : Overlay() {
    var vehicles: List<Vehicle> = emptyList()
    var selectedId: String? = null
    var accent: Int = 0xFF2DE1D3.toInt()
    var light: Boolean = false

    private val dens = mapView.context.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = try {
            ResourcesCompat.getFont(mapView.context, R.font.chakra_bold)
        } catch (_: Exception) {
            null
        } ?: Typeface.DEFAULT_BOLD
    }
    private val pt = Point()
    private val rect = RectF()
    private val arrow = Path()

    // Где что нарисовали — чтобы понять, по какой машине нажали.
    private var hitX = FloatArray(0)
    private var hitY = FloatArray(0)
    private var hitV: List<Vehicle> = emptyList()

    override fun draw(c: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val proj = mapView.projection
        val zoom = mapView.zoomLevelDouble
        val big = zoom >= 13.5
        val nowSec = System.currentTimeMillis() / 1000
        val w = c.width
        val h = c.height
        val list = vehicles
        // Выбранную рисуем последней — поверх остальных.
        val ordered = if (selectedId != null) list.sortedBy { it.id == selectedId } else list
        if (hitX.size < ordered.size) {
            hitX = FloatArray(ordered.size); hitY = FloatArray(ordered.size)
        }
        val drawn = ArrayList<Vehicle>(ordered.size)
        var n = 0
        val margin = 40 * dens
        for (v in ordered) {
            proj.toPixels(GeoPoint(v.lat, v.lon), pt)
            val x = pt.x.toFloat()
            val y = pt.y.toFloat()
            if (x < -margin || y < -margin || x > w + margin || y > h + margin) continue
            val age = v.ageSec(nowSec)
            val stale = age != null && age > 180
            val alpha = if (stale) 110 else 255
            val sel = v.id == selectedId
            if (big || sel) drawPill(c, v, x, y, alpha, sel) else drawDot(c, v, x, y, alpha)
            hitX[n] = x; hitY[n] = y; n++
            drawn.add(v)
        }
        hitV = drawn
    }

    private fun drawDot(c: Canvas, v: Vehicle, x: Float, y: Float, alpha: Int) {
        val r = 4.5f * dens
        fill.color = v.kind.color; fill.alpha = alpha
        c.drawCircle(x, y, r, fill)
        stroke.color = if (light) 0xFFFFFFFF.toInt() else 0xFF0A0E11.toInt()
        stroke.alpha = alpha
        stroke.strokeWidth = 1.5f * dens
        c.drawCircle(x, y, r, stroke)
    }

    private fun drawPill(c: Canvas, v: Vehicle, x: Float, y: Float, alpha: Int, sel: Boolean) {
        text.textSize = 11.5f * dens
        val label = v.route
        val tw = text.measureText(label)
        val hh = 10f * dens
        val half = maxOf(hh, tw / 2 + 6f * dens)

        // Стрелка направления — маленький треугольник за таблеткой.
        val b = v.bearing
        if (b != null) {
            c.save()
            c.rotate(b, x, y)
            arrow.reset()
            val tip = maxOf(hh, half) + 7f * dens
            arrow.moveTo(x, y - tip)
            arrow.lineTo(x - 5.5f * dens, y - tip + 8f * dens)
            arrow.lineTo(x + 5.5f * dens, y - tip + 8f * dens)
            arrow.close()
            fill.color = v.kind.color; fill.alpha = alpha
            c.drawPath(arrow, fill)
            c.restore()
        }

        rect.set(x - half, y - hh, x + half, y + hh)
        if (sel) {
            fill.color = accent; fill.alpha = 255
            val pad = 3.5f * dens
            c.drawRoundRect(rect.left - pad, rect.top - pad, rect.right + pad, rect.bottom + pad, hh + pad, hh + pad, fill)
        }
        fill.color = v.kind.color; fill.alpha = alpha
        c.drawRoundRect(rect, hh, hh, fill)
        stroke.color = if (light) 0xFFFFFFFF.toInt() else 0xFF0A0E11.toInt()
        stroke.alpha = alpha
        stroke.strokeWidth = 1.5f * dens
        c.drawRoundRect(rect, hh, hh, stroke)

        text.color = 0xFF0A0E11.toInt(); text.alpha = alpha
        val ty = y - (text.descent() + text.ascent()) / 2
        c.drawText(label, x, ty, text)
    }

    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        val list = hitV
        var best = -1
        var bestD = (26 * dens) * (26 * dens)
        for (i in list.indices) {
            val dx = hitX[i] - e.x
            val dy = hitY[i] - e.y
            val d = dx * dx + dy * dy
            if (d <= bestD) { bestD = d; best = i }
        }
        return if (best >= 0) {
            onTap(list[best]); true
        } else {
            onTap(null); false
        }
    }
}
