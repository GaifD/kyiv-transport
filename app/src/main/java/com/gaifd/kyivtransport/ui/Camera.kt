package com.gaifd.kyivtransport.ui

import org.osmdroid.api.IGeoPoint
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.TileSystem
import org.osmdroid.views.MapView
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.sin

/** Движение карты с поправкой на поиск сверху и панель снизу: «центр» — середина видимой части. */
class Camera(private val map: MapView) {
    var top = 0
    var bottom = 0

    private val shift: Double get() = (bottom - top) / 2.0

    private fun mercX(lon: Double) = (lon + 180) / 360
    private fun mercY(lat: Double): Double {
        val s = sin(Math.toRadians(lat))
        return 0.5 - ln((1 + s) / (1 - s)) / (4 * PI)
    }
    private fun geo(x: Double, y: Double) =
        GeoPoint(Math.toDegrees(2 * atan(exp((0.5 - y) * 2 * PI)) - PI / 2), x * 360 - 180)

    val center: IGeoPoint
        get() = map.projection.fromPixels(map.width / 2, (map.height / 2 - shift).toInt())

    private fun whenReady(f: () -> Unit) {
        if (map.height > 0) f() else map.addOnFirstLayoutListener { _, _, _, _, _ -> f() }
    }

    fun go(lat: Double, lon: Double, zoom: Double = map.zoomLevelDouble, animate: Boolean = true) = whenReady {
        val to = geo(mercX(lon), mercY(lat) + shift / TileSystem.MapSize(zoom))
        if (animate) map.controller.animateTo(to, zoom, 500L) else {
            map.controller.setZoom(zoom)
            map.controller.setCenter(to)
        }
    }

    /** Показать все точки. */
    fun fit(points: List<Pair<Double, Double>>, padding: Int, maxZoom: Double = 16.5) = whenReady {
        if (points.isEmpty()) return@whenReady
        val xs = points.map { mercX(it.second) }
        val ys = points.map { mercY(it.first) }
        val w = (map.width - 2.0 * padding).coerceAtLeast(100.0)
        val h = (map.height - top - bottom - 2.0 * padding).coerceAtLeast(100.0)
        val tile = TileSystem.getTileSize().toDouble()
        val zx = log2(w / (tile * (xs.max() - xs.min()).coerceAtLeast(1e-9)))
        val zy = log2(h / (tile * (ys.max() - ys.min()).coerceAtLeast(1e-9)))
        val zoom = minOf(zx, zy, maxZoom).coerceAtLeast(map.minZoomLevel)
        val mid = geo((xs.max() + xs.min()) / 2, (ys.max() + ys.min()) / 2)
        go(mid.latitude, mid.longitude, zoom)
    }
}
