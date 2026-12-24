package com.gaifd.kyivtransport.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Метро. Где поезда на самом деле, город не сообщает и поминутного графика не публикует: есть первый и последний поезд
 * по станциям и интервалы по часам. По ним и расставляем поезда, так что место поезда — расчётное.
 */
class Metro(val lines: List<MetroLine>) {
    class Now(
        /** Поезда на линии. */
        val running: List<Track>,
        /** Ещё не вышли с начальной станции, но скоро поедут. */
        val waiting: List<Track>,
    )

    fun line(number: String): MetroLine? = lines.firstOrNull { it.route.number == number }

    fun at(nowSec: Long): Now {
        val running = ArrayList<Track>()
        val waiting = ArrayList<Track>()
        val t = ServiceTime.of(nowSec)
        for (l in lines) for (d in l.dirs) d.collect(l, t, nowSec, running, waiting)
        return Now(running, waiting)
    }

    companion object {
        /** Стоянка на станции, секунды. */
        const val DWELL = 25
        private const val PREFIX = "metro:"

        fun isTrain(vehicleId: String) = vehicleId.startsWith(PREFIX)
        internal fun trainId(line: String, dir: Int, phase: Int) = "$PREFIX$line:$dir:$phase"

        /** firstId — с какого номера нумеровать станции, чтобы не совпали с остановками. */
        fun parse(j: JSONArray?, firstId: Int, decode: (String) -> Pair<DoubleArray, DoubleArray>): Metro? {
            if (j == null || j.length() == 0) return null
            var id = firstId
            return Metro(List(j.length()) { n ->
                val o = j.getJSONObject(n)
                val number = o.getString("n")
                val stations = HashMap<String, Stop>()
                val raw = o.getJSONArray("dirs")
                val rails = List(raw.length()) { k ->
                    val d = raw.getJSONObject(k)
                    val (la, lo) = decode(d.getString("line"))
                    val sa = d.getJSONArray("stops")
                    val stops = List(sa.length()) { i ->
                        val s = sa.getJSONArray(i)
                        // Станция одна на оба направления.
                        stations.getOrPut(s.getString(0)) { Stop(id++, s.getString(0), s.getDouble(1), s.getDouble(2), metro = true) }
                    }
                    RouteLine(k, stops.last().name, "metro", la, lo, stops)
                }
                val run = o.optJSONArray("run")?.let { it.getString(0) to it.getString(1) }
                val dirs = List(raw.length()) { k ->
                    val d = raw.getJSONObject(k)
                    val names = rails[k].stops.map { it.name }
                    val range = run?.let { (a, b) ->
                        val x = names.indexOf(a)
                        val y = names.indexOf(b)
                        minOf(x, y).coerceAtLeast(0)..maxOf(x, y)
                    } ?: names.indices
                    MetroDir(
                        rails[k], ints(d.getJSONArray("at")), pairs(d.getJSONArray("starts")), d.getInt("last"),
                        pairs(d.getJSONArray("work")), pairs(d.getJSONArray("rest")), range,
                    )
                }
                val ends = rails[0].stops
                val route = RouteInfo("metro$number", number, Kind.METRO, "${o.getString("name")}: ${ends.first().name} — ${ends.last().name}", rails)
                MetroLine(route, o.getString("name"), dirs, o.optString("note").ifEmpty { null })
            })
        }

        private fun ints(a: JSONArray) = IntArray(a.length()) { a.getInt(it) }
        private fun pairs(a: JSONArray) = List(a.length()) { ints(a.getJSONArray(it)) }
    }
}

/** note — почему ходит не вся линия. */
class MetroLine(val route: RouteInfo, val name: String, val dirs: List<MetroDir>, val note: String?)

/** Время внутри «дня метро»: он кончается не в полночь, а после последнего поезда. */
class ServiceTime(val sec: Int, val rest: Boolean) {
    companion object {
        private val KYIV = ZoneId.of("Europe/Kiev")
        private const val NIGHT_END = 3 * 3600

        fun of(epochSec: Long): ServiceTime {
            val z = Instant.ofEpochSecond(epochSec).atZone(KYIV)
            val s = z.toLocalTime().toSecondOfDay()
            val late = s < NIGHT_END
            val day = (if (late) z.minusDays(1) else z).dayOfWeek
            return ServiceTime(if (late) s + 86400 else s, day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY)
        }
    }
}

class MetroDir(
    val line: RouteLine,
    /** Отправление с каждой станции, секунды от выхода с начальной; для конечной — прибытие. */
    private val at: IntArray,
    /** Откуда утром выходят первые поезда: станция и время. */
    private val starts: List<IntArray>,
    /** Последний поезд с начальной. */
    val last: Int,
    /** Интервал в начале и в конце каждого часа с 6 до 24. */
    private val work: List<IntArray>,
    private val rest: List<IntArray>,
    /** Станции, между которыми поезда сейчас ходят. */
    val open: IntRange,
) {
    /** Поезд: когда он вышел (или вышел бы) с начальной и с какой станции едет на самом деле. */
    private class Run(val phase: Int, val from: Int)

    val first: Int = starts.first()[1]
    private val workRuns by lazy { runs(work) }
    private val restRuns by lazy { runs(rest) }

    /** Интервал в это время дня, секунды. */
    fun headway(t: Int, rest: Boolean): Double = headway(t, if (rest) this.rest else work)

    private fun headway(t: Int, hours: List<IntArray>): Double {
        val x = ((t - 6 * 3600) / 3600.0).coerceIn(0.0, hours.size - 1e-6)
        val h = hours[x.toInt()]
        return h[0] + (h[1] - h[0]) * (x - x.toInt())
    }

    /** Отправления за день: первый и последний — точно по данным метро, между ними — по интервалам. */
    private fun runs(hours: List<IntArray>): List<Run> {
        val step = 15
        val n = (last - first) / step
        val sum = DoubleArray(n + 1)
        for (i in 1..n) sum[i] = sum[i - 1] + step / headway(first + i * step, hours)
        val count = sum[n].roundToInt().coerceAtLeast(1)
        val out = ArrayList<Run>()
        for (s in starts.drop(1)) (s[1] - at[s[0]]).let { if (it < first) out.add(Run(it, s[0])) }
        var i = 0
        for (k in 0..count) {
            val want = sum[n] * k / count
            while (i < n && sum[i] < want) i++
            out.add(Run(if (k == count) last else first + i * step, 0))
        }
        return out.sortedBy { it.phase }
    }

    private fun arrival(i: Int) = if (i == 0) at[0] - Metro.DWELL else if (i == at.lastIndex) at[i] else at[i] - Metro.DWELL

    internal fun collect(l: MetroLine, t: ServiceTime, nowSec: Long, running: MutableList<Track>, waiting: MutableList<Track>) {
        for (r in if (t.rest) restRuns else workRuns) {
            val from = maxOf(r.from, open.first)
            val x = t.sec - r.phase
            if (from >= open.last || x > at[open.last] || x < arrival(from) - SOON) continue
            val i = (from..open.last).lastOrNull { arrival(it) <= x } ?: from
            // Стоит на станции i или едет от неё к следующей.
            var meters = line.stopAt[i]
            var speed = 0.0
            if (i < open.last && x > at[i]) {
                val run = (arrival(i + 1) - at[i]).coerceAtLeast(1).toDouble()
                val gap = line.stopAt[i + 1] - line.stopAt[i]
                val (way, v) = ride((x - at[i]) / run)
                meters += way * gap
                speed = v * gap / run * 3.6
            }
            val (la, lo) = line.pointAt(meters)
            val due = LongArray(at.size) { k -> if (k in from..open.last) nowSec + arrival(k) - x else Track.NEVER }
            val v = Vehicle(
                Metro.trainId(l.route.number, line.dir, r.phase), Kind.METRO, l.route.number, l.route.id, null,
                la, lo, line.headingAt(meters), speed.toFloat(), nowSec,
            )
            (if (x >= arrival(from)) running else waiting).add(Track(v, l.route, line, meters, due))
        }
    }

    private companion object {
        /** За сколько до выхода показывать поезд в списке прибытий. */
        const val SOON = 40 * 60

        /** Доля пути и относительная скорость на доле времени u: разгон, ровный ход, торможение. */
        fun ride(u: Double): Pair<Double, Double> {
            val a = 0.2
            val top = 1 / (1 - a)
            return when {
                u <= 0 -> 0.0 to 0.0
                u >= 1 -> 1.0 to 0.0
                u < a -> top * u * u / (2 * a) to top * u / a
                u > 1 - a -> (1 - top * (1 - u) * (1 - u) / (2 * a)) to top * (1 - u) / a
                else -> top * (u - a / 2) to top
            }
        }
    }
}
