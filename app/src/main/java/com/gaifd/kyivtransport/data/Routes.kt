package com.gaifd.kyivtransport.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

data class Stop(val name: String, val lat: Double, val lon: Double)

/** Одно направление маршрута: линия, остановки по порядку, конечная. */
class RouteLine(
    val dir: Int,
    /** Конечная, куда едет машина в этом направлении. */
    val head: String,
    /** Откуда линия: "osm" — точно по улицам, "gtfs" — грубо по городским данным. */
    val src: String,
    val lat: DoubleArray,
    val lon: DoubleArray,
    val stops: List<Stop>,
) {
    // Плоские метры для быстрых расчётов.
    private val x = DoubleArray(lat.size) { lon[it] * MX }
    private val y = DoubleArray(lat.size) { lat[it] * MY }

    /** Положение каждой остановки вдоль линии (номер сегмента + доля). */
    val stopPos: DoubleArray by lazy { DoubleArray(stops.size) { project(stops[it].lat, stops[it].lon).pos } }

    class Hit(val dist: Double, val pos: Double, val heading: Double)

    /** Ближайшая точка линии: расстояние в метрах, положение вдоль линии, курс линии там (0° — север). */
    fun project(la: Double, lo: Double): Hit {
        val px = lo * MX
        val py = la * MY
        var bestD = Double.MAX_VALUE
        var bestPos = 0.0
        var bestI = 0
        for (i in 0 until x.size - 1) {
            val dx = x[i + 1] - x[i]
            val dy = y[i + 1] - y[i]
            val l2 = dx * dx + dy * dy
            val t = if (l2 == 0.0) 0.0 else (((px - x[i]) * dx + (py - y[i]) * dy) / l2).coerceIn(0.0, 1.0)
            val d = hypot(px - (x[i] + t * dx), py - (y[i] + t * dy))
            if (d < bestD) { bestD = d; bestPos = i + t; bestI = i }
        }
        val hx = x[bestI + 1] - x[bestI]
        val hy = y[bestI + 1] - y[bestI]
        val heading = (Math.toDegrees(atan2(hx, hy)) + 360) % 360
        return Hit(bestD, bestPos, heading)
    }

    /** Следующая остановка после положения pos (с запасом ~30 м, чтобы стоящая на остановке машина её не «пропустила»). */
    fun nextStop(pos: Double): Stop? {
        for (i in stops.indices) if (stopPos[i] >= pos - 0.15) return stops[i]
        return null
    }

    companion object {
        const val MX = 70_913.0
        const val MY = 111_320.0
    }
}

class RouteInfo(val id: String, val number: String, val kind: Kind, val name: String, val dirs: List<RouteLine>)

/** Куда едет конкретная машина: направление и положение на нём. */
class Heading(val route: RouteInfo, val line: RouteLine, val pos: Double, val next: Stop?)

object Routes {
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready

    var version: String = ""
        private set
    private var byId: Map<String, RouteInfo> = emptyMap()

    suspend fun load(ctx: Context) {
        if (_ready.value) return
        withContext(Dispatchers.IO) {
            runCatching {
                val text = GZIPInputStream(ctx.assets.open("routes.json.gz")).use { it.readBytes().toString(Charsets.UTF_8) }
                val j = JSONObject(text)
                version = j.optString("v")
                val stopsArr = j.getJSONArray("stops")
                val stops = List(stopsArr.length()) {
                    val s = stopsArr.getJSONArray(it)
                    Stop(s.getString(0), s.getDouble(1), s.getDouble(2))
                }
                val routes = j.getJSONObject("routes")
                val map = HashMap<String, RouteInfo>()
                for (id in routes.keys()) {
                    val r = routes.getJSONObject(id)
                    val dirsArr = r.getJSONArray("dirs")
                    val dirs = List(dirsArr.length()) { i ->
                        val d = dirsArr.getJSONObject(i)
                        val (la, lo) = decode(d.getString("line"))
                        val sa = d.getJSONArray("stops")
                        RouteLine(
                            dir = d.getInt("d"),
                            head = d.optString("h"),
                            src = d.optString("src"),
                            lat = la, lon = lo,
                            stops = List(sa.length()) { k -> stops[sa.getInt(k)] },
                        )
                    }.filter { it.lat.size >= 2 }
                    map[id] = RouteInfo(id, r.getString("n"), Kind.fromCode(id), r.optString("name"), dirs)
                }
                byId = map
            }
        }
        _ready.value = true
    }

    fun route(routeId: String?): RouteInfo? = routeId?.let { byId[it] }

    /** Маршрут по виду и номеру (ключ «вид:номер»). */
    fun find(key: String): RouteInfo? {
        val r = RouteRef.parse(key) ?: return null
        return byId.values.firstOrNull { it.kind == r.kind && it.number.equals(r.route, true) }
    }

    /**
     * Определяем направление машины: ближайшая линия маршрута, у которой курс совпадает с курсом машины.
     * Курс сервер присылает почти всегда; без него — просто ближайшая линия.
     */
    fun headingOf(v: Vehicle): Heading? {
        val r = route(v.routeId) ?: return null
        if (r.dirs.isEmpty()) return null
        var best: Heading? = null
        var bestScore = Double.MAX_VALUE
        for (line in r.dirs) {
            val hit = line.project(v.lat, v.lon)
            val b = v.bearing
            val penalty = if (b == null) 0.0 else {
                val diff = abs(((b - hit.heading + 540) % 360) - 180)
                if (diff > 100) 400.0 else diff * 0.5
            }
            val score = hit.dist + penalty
            if (score < bestScore) {
                bestScore = score
                best = Heading(r, line, hit.pos, null)
            }
        }
        return best?.let { Heading(it.route, it.line, it.pos, it.line.nextStop(it.pos)) }
    }

    /** Google encoded polyline → широты и долготы. */
    private fun decode(s: String): Pair<DoubleArray, DoubleArray> {
        val la = ArrayList<Double>()
        val lo = ArrayList<Double>()
        var i = 0
        var lat = 0
        var lng = 0
        while (i < s.length) {
            var shift = 0
            var result = 0
            var b: Int
            do { b = s[i++].code - 63; result = result or ((b and 0x1f) shl shift); shift += 5 } while (b >= 0x20)
            lat += if (result and 1 != 0) (result shr 1).inv() else result shr 1
            shift = 0; result = 0
            do { b = s[i++].code - 63; result = result or ((b and 0x1f) shl shift); shift += 5 } while (b >= 0x20)
            lng += if (result and 1 != 0) (result shr 1).inv() else result shr 1
            la.add(lat / 1e5); lo.add(lng / 1e5)
        }
        return la.toDoubleArray() to lo.toDoubleArray()
    }

}
