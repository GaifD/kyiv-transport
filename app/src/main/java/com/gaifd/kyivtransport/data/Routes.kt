package com.gaifd.kyivtransport.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot

/** Остановка: одна платформа на одной стороне улицы. */
class Stop(val id: Int, val name: String, val lat: Double, val lon: Double, val metro: Boolean = false) {
    /** Для избранного: номер меняется при обновлении данных, название и место — почти никогда. */
    val key: String get() = "$name|$lat|$lon"

    /** Кто здесь останавливается. */
    var serves: List<Serve> = emptyList()
        internal set

    /** Куда отсюда едут: название следующей остановки — так различают две стороны улицы. */
    var toward: String? = null
        internal set

    fun distanceTo(la: Double, lo: Double): Double =
        hypot((lon - lo) * RouteLine.MX, (lat - la) * RouteLine.MY)
}

/** Маршрут на остановке: какое направление и которая по счёту остановка. */
class Serve(val route: RouteInfo, val line: RouteLine, val index: Int) {
    val terminal: Boolean get() = index == line.stops.lastIndex
}

/** Одно направление маршрута: линия, остановки по порядку, конечная. */
class RouteLine(
    val dir: Int,
    /** Конечная, куда едет машина в этом направлении. */
    val head: String,
    /** Откуда линия: "osm" и "match" — точно по улицам, "gtfs" — грубо по городским данным. */
    val src: String,
    val lat: DoubleArray,
    val lon: DoubleArray,
    val stops: List<Stop>,
) {
    // Плоские метры для быстрых расчётов.
    private val x = DoubleArray(lat.size) { lon[it] * MX }
    private val y = DoubleArray(lat.size) { lat[it] * MY }

    /** Метры от начала линии до каждой её вершины. */
    private val cum = DoubleArray(lat.size).also { c ->
        for (i in 1 until c.size) c[i] = c[i - 1] + hypot(x[i] - x[i - 1], y[i] - y[i - 1])
    }
    val length: Double get() = cum.last()

    /** Где вдоль линии стоит каждая остановка, метры от начала. Значения не убывают. */
    val stopAt: DoubleArray by lazy {
        var from = 0.0
        DoubleArray(stops.size) { i ->
            val s = stops[i]
            val m = passAfter(s.lat, s.lon, from)
            from = m
            m
        }
    }

    class Hit(val dist: Double, val meters: Double, val heading: Double)

    private inline fun eachSegment(la: Double, lo: Double, f: (dist: Double, meters: Double, i: Int) -> Unit) {
        val px = lo * MX
        val py = la * MY
        for (i in 0 until x.size - 1) {
            val dx = x[i + 1] - x[i]
            val dy = y[i + 1] - y[i]
            val l2 = dx * dx + dy * dy
            val t = if (l2 == 0.0) 0.0 else (((px - x[i]) * dx + (py - y[i]) * dy) / l2).coerceIn(0.0, 1.0)
            f(hypot(px - (x[i] + t * dx), py - (y[i] + t * dy)), cum[i] + t * (cum[i + 1] - cum[i]), i)
        }
    }

    /**
     * Ближайшая точка линии. Если известен курс машины, участки, идущие в другую сторону, штрафуются:
     * маршрут может пройти одну улицу туда и обратно.
     */
    fun project(la: Double, lo: Double, course: Float? = null): Hit {
        var bestScore = Double.MAX_VALUE
        var best = Hit(Double.MAX_VALUE, 0.0, 0.0)
        eachSegment(la, lo) { d, m, i ->
            if (d < bestScore) {
                val h = (Math.toDegrees(atan2(x[i + 1] - x[i], y[i + 1] - y[i])) + 360) % 360
                val score = d + if (course == null) 0.0 else turnPenalty(course, h)
                if (score < bestScore) { bestScore = score; best = Hit(d, m, h) }
            }
        }
        return best
    }

    /** Первое место после from, где линия проходит мимо точки (почти так же близко, как в лучшем месте). */
    private fun passAfter(la: Double, lo: Double, from: Double): Double {
        var min = Double.MAX_VALUE
        eachSegment(la, lo) { d, m, _ -> if (m >= from && d < min) min = d }
        if (min > 250) return from
        var bestM = from
        var bestD = Double.MAX_VALUE
        eachSegment(la, lo) { d, m, _ ->
            if (m >= from && d <= min + 15) {
                // Уже нашли подходящий проход и ушли от него дальше 60 м — следующий проход не нужен.
                if (bestD == Double.MAX_VALUE || (m - bestM < 60 && d < bestD)) { bestD = d; bestM = m }
            }
        }
        return bestM
    }

    /** Точка линии на расстоянии m от начала: номер вершины перед ней и доля сегмента. */
    fun position(m: Double): Double {
        var lo = 0
        var hi = cum.size - 1
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (cum[mid] <= m) lo = mid else hi = mid
        }
        val seg = cum[hi] - cum[lo]
        return lo + if (seg == 0.0) 0.0 else ((m - cum[lo]) / seg).coerceIn(0.0, 1.0)
    }

    fun pointAt(m: Double): Pair<Double, Double> {
        val p = position(m)
        val i = floor(p).toInt().coerceIn(0, lat.size - 2)
        val t = p - i
        return (lat[i] + (lat[i + 1] - lat[i]) * t) to (lon[i] + (lon[i + 1] - lon[i]) * t)
    }

    /** Куда смотрит линия в этом месте, градусы. */
    fun headingAt(m: Double): Float {
        val i = floor(position(m)).toInt().coerceIn(0, lat.size - 2)
        return ((Math.toDegrees(atan2(x[i + 1] - x[i], y[i + 1] - y[i])) + 360) % 360).toFloat()
    }

    /** Номер следующей остановки (машина, стоящая на остановке, её ещё не проехала) или null после конечной. */
    fun nextStop(m: Double): Int? = stopAt.indexOfFirst { it >= m - 30 }.takeIf { it >= 0 }

    companion object {
        const val MX = 70_913.0
        const val MY = 111_320.0

        fun turnPenalty(course: Float, heading: Double): Double {
            val diff = abs(((course - heading + 540) % 360) - 180)
            return if (diff > 100) 400.0 else diff * 0.5
        }
    }
}

class RouteInfo(val id: String, val number: String, val kind: Kind, val name: String, val dirs: List<RouteLine>) {
    val key: String get() = "${kind.code}:$number"
}

/** Машина на своём маршруте: направление и сколько метров линии уже проехала. */
class Track(
    val vehicle: Vehicle, val route: RouteInfo, val line: RouteLine, val meters: Double,
    /** Когда будет на каждой остановке, если едет по графику (метро); NEVER — туда не едет. */
    val due: LongArray? = null,
) {
    companion object { const val NEVER = Long.MAX_VALUE }
}

/** Все маршруты и остановки. Неизменяемый: собирается один раз при запуске. */
class Network(
    val version: String,
    val built: String,
    val stops: List<Stop>,
    val routes: List<RouteInfo>,
    val fleet: Fleet = Fleet.EMPTY,
    val metro: Metro? = null,
) {
    private val byId = routes.associateBy { it.id }
    private val byKey = routes.associateBy { it.key.lowercase() }

    init {
        val serves = HashMap<Int, ArrayList<Serve>>()
        for (r in routes) for (l in r.dirs) {
            l.stops.forEachIndexed { i, s -> serves.getOrPut(s.id) { ArrayList() }.add(Serve(r, l, i)) }
        }
        for (s in stops) {
            val list = serves[s.id].orEmpty()
            s.serves = list.distinctBy { it.line }
            // У станции метро платформы общие, «в сторону» у неё нет.
            if (!s.metro) s.toward = list.mapNotNull { it.line.stops.getOrNull(it.index + 1)?.name }
                .filter { it != s.name }
                .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        }
    }

    /** Остановки, где кто-то останавливается. */
    val served: List<Stop> = stops.filter { it.serves.isNotEmpty() }

    fun route(routeId: String?): RouteInfo? = routeId?.let { byId[it] }
    fun find(key: String): RouteInfo? = byKey[key.lowercase()]

    fun nearest(la: Double, lo: Double, count: Int, radius: Double = 1500.0): List<Stop> =
        served.map { it to it.distanceTo(la, lo) }.filter { it.second <= radius }
            .sortedBy { it.second }.take(count).map { it.first }

    /** Остановка по ключу из избранного; после обновления данных координаты могли чуть сдвинуться. */
    fun stopByKey(key: String): Stop? {
        val p = key.split('|')
        if (p.size != 3) return null
        val la = p[1].toDoubleOrNull() ?: return null
        val lo = p[2].toDoubleOrNull() ?: return null
        val near = served.minByOrNull { it.distanceTo(la, lo) + if (it.name == p[0]) 0.0 else 40.0 } ?: return null
        return near.takeIf { it.distanceTo(la, lo) < 80 }
    }

    /** Где машина на своём маршруте: ближайшее направление, идущее туда же, куда едет машина. */
    fun locate(v: Vehicle): Track? {
        val r = route(v.routeId) ?: find(v.routeKey) ?: return null
        var best: Track? = null
        var bestScore = Double.MAX_VALUE
        for (line in r.dirs) {
            val hit = line.project(v.lat, v.lon, v.bearing)
            val score = hit.dist + (v.bearing?.let { RouteLine.turnPenalty(it, hit.heading) } ?: 0.0)
            // Далеко от линии — машина в депо или в объезде, прогноз по ней бессмысленный.
            if (hit.dist < 300 && score < bestScore) {
                bestScore = score
                best = Track(v, r, line, hit.meters)
            }
        }
        return best
    }

    companion object {
        /** spare — откуда взять модели машин и метро, если в самом файле их нет. */
        fun parse(text: String, spare: JSONObject? = null): Network {
            val j = JSONObject(text)
            val sa = j.getJSONArray("stops")
            val ground = List(sa.length()) {
                val s = sa.getJSONArray(it)
                Stop(it, s.getString(0), s.getDouble(1), s.getDouble(2))
            }
            val rj = j.getJSONObject("routes")
            val routes = ArrayList<RouteInfo>()
            for (id in rj.keys()) {
                val r = rj.getJSONObject(id)
                val da = r.getJSONArray("dirs")
                val dirs = List(da.length()) { i ->
                    val d = da.getJSONObject(i)
                    val (la, lo) = decode(d.getString("line"))
                    val ids = d.getJSONArray("stops")
                    RouteLine(d.getInt("d"), d.optString("h"), d.optString("src"), la, lo, List(ids.length()) { k -> ground[ids.getInt(k)] })
                }.filter { it.lat.size >= 2 }
                if (dirs.isNotEmpty()) routes.add(RouteInfo(id, r.getString("n"), Kind.fromCode(id), r.optString("name"), dirs))
            }
            // Без моделей и метро приложение проживёт, без маршрутов — нет: ошибка в них не должна портить остальное.
            fun <T> extra(read: (JSONObject) -> T?): T? =
                runCatching { read(j) }.getOrNull() ?: spare?.let { runCatching { read(it) }.getOrNull() }
            val fleet = extra { Fleet.parse(it.optJSONObject("fleet")) } ?: Fleet.EMPTY
            val metro = extra { Metro.parse(it.optJSONArray("metro"), ground.size, ::decode) }
            metro?.lines?.forEach { routes.add(it.route) }
            val stops = ground + metro?.lines.orEmpty().flatMap { it.route.dirs.first().stops }
            return Network(j.optString("v"), j.optString("built"), stops, routes, fleet, metro)
        }

        /** Google encoded polyline → широты и долготы. */
        private fun decode(s: String): Pair<DoubleArray, DoubleArray> {
            val la = ArrayList<Double>()
            val lo = ArrayList<Double>()
            var i = 0
            var lat = 0
            var lng = 0
            fun next(): Int {
                var shift = 0
                var result = 0
                var b: Int
                do { b = s[i++].code - 63; result = result or ((b and 0x1f) shl shift); shift += 5 } while (b >= 0x20)
                return if (result and 1 != 0) (result shr 1).inv() else result shr 1
            }
            while (i < s.length) {
                lat += next()
                lng += next()
                la.add(lat / 1e5); lo.add(lng / 1e5)
            }
            return la.toDoubleArray() to lo.toDoubleArray()
        }
    }
}

/**
 * Откуда берутся маршруты: файл из APK или более свежий, скачанный с GitHub
 * (его каждую неделю пересобирает workflow «Update route data»).
 */
object Routes {
    private const val URL_FRESH = "https://raw.githubusercontent.com/GaifD/kyiv-transport/main/app/src/main/assets/routes.bin"
    private const val CHECK_EVERY_MS = 24 * 60 * 60 * 1000L
    private const val MAX_BYTES = 5_000_000

    private val _network = MutableStateFlow<Network?>(null)
    val network: StateFlow<Network?> = _network

    /** Скачан новый файл, но открытые экраны держатся за старые маршруты — подменим при следующем открытии. */
    @Volatile private var pending = false

    private fun file(ctx: Context) = File(ctx.filesDir, "routes.bin")

    private fun unpack(bytes: ByteArray) = GZIPInputStream(bytes.inputStream()).use { it.readBytes().toString(Charsets.UTF_8) }

    /** Дата сборки данных («2026-12-22») — она в самом начале файла. */
    internal fun builtOf(text: String): String =
        Regex("\"built\":\"(\\d{4}-\\d{2}-\\d{2})\"").find(text.take(200))?.groupValues?.get(1).orEmpty()

    suspend fun load(ctx: Context) {
        if (_network.value != null && !pending) return
        _network.value = withContext(Dispatchers.IO) {
            // Внутри gzip, но не с расширением .gz: такие файлы сборщик распаковывает и переименовывает.
            val bundled = unpack(ctx.assets.open("routes.bin").use { it.readBytes() })
            val saved = runCatching { file(ctx).takeIf { it.exists() }?.let { unpack(it.readBytes()) } }.getOrNull()
            pending = false
            // После обновления приложения файл в APK может быть новее скачанного.
            saved?.takeIf { builtOf(it) > builtOf(bundled) }?.let { fresh ->
                runCatching { Network.parse(fresh, JSONObject(bundled)) }.getOrNull()
            }
                ?: Network.parse(bundled)
        }
    }

    /** Раз в сутки спрашивает, нет ли маршрутов посвежее. Не вышло — попробуем при следующем запуске. */
    suspend fun update(ctx: Context, prefs: Prefs) {
        val current = _network.value ?: return
        val now = System.currentTimeMillis()
        if (now - prefs.routesCheckedAt in 0 until CHECK_EVERY_MS) return
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = URL(URL_FRESH).openConnection() as HttpURLConnection
                conn.connectTimeout = 10_000
                conn.readTimeout = 20_000
                if (prefs.routesEtag.isNotEmpty()) conn.setRequestProperty("If-None-Match", prefs.routesEtag)
                try {
                    when (conn.responseCode) {
                        304 -> prefs.routesCheckedAt = now
                        200 -> {
                            val bytes = conn.inputStream.use { it.readBytes() }
                            if (accept(ctx, bytes, current)) pending = true
                            prefs.routesEtag = conn.getHeaderField("ETag").orEmpty()
                            prefs.routesCheckedAt = now
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            }
        }
    }

    /** Сохраняет скачанное, только если оно новее и похоже на правду: битый файл не должен оставить без маршрутов. */
    internal fun accept(ctx: Context, bytes: ByteArray, current: Network): Boolean {
        if (bytes.size > MAX_BYTES) return false
        val fresh = runCatching { Network.parse(unpack(bytes)) }.getOrNull() ?: return false
        if (fresh.built <= current.built) return false
        if (fresh.routes.size < current.routes.size * 0.6 || fresh.served.size < current.served.size * 0.6) return false
        val tmp = File(ctx.filesDir, "routes.tmp")
        tmp.writeBytes(bytes)
        return tmp.renameTo(file(ctx))
    }

    internal fun reset(ctx: Context) {
        file(ctx).delete()
        _network.value = null
        pending = false
    }
}
