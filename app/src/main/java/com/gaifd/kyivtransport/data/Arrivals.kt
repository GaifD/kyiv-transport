package com.gaifd.kyivtransport.data

import java.util.IdentityHashMap
import kotlin.math.roundToInt

/** Машина, которая едет к остановке. */
class Arrival(val track: Track, val seconds: Int, val stopsLeft: Int) {
    val minutes: Int get() = (seconds / 60.0).roundToInt()
}

/**
 * Прогноз прибытия. Расписания в реальном времени город не отдаёт, поэтому считаем сами:
 * сколько метров линии осталось до остановки и средняя скорость с учётом остановок и светофоров.
 */
class Arrivals(tracks: List<Track>, /** Ещё не вышли на линию, но в прибытиях уже нужны. */ waiting: List<Track> = emptyList()) {
    private val soon = waiting.groupBy { it.line }
    private val byLine = IdentityHashMap<RouteLine, MutableList<Track>>()
    private val byVehicle = tracks.associateBy { it.vehicle.id }

    init {
        for (t in tracks) byLine.getOrPut(t.line) { ArrayList() }.add(t)
    }

    fun track(vehicleId: String): Track? = byVehicle[vehicleId]
    fun onLine(line: RouteLine): List<Track> = byLine[line].orEmpty()

    /** Все, кто едет к остановке, ближайшие первыми. */
    fun at(stop: Stop, nowSec: Long): List<Arrival> {
        val out = ArrayList<Arrival>()
        for (s in stop.serves) {
            if (s.terminal) continue // отсюда уже не уехать
            for (t in onLine(s.line)) eta(t, s.index, nowSec)?.let { out.add(it) }
            for (t in soon[s.line].orEmpty()) eta(t, s.index, nowSec)?.let { out.add(it) }
        }
        return out.sortedBy { it.seconds }
    }

    /** Когда машина будет на остановке с номером index своего направления; null — уже проехала или данные старые. */
    fun eta(t: Track, index: Int, nowSec: Long): Arrival? {
        t.due?.let { due ->
            if (due[index] == Track.NEVER) return null
            val sec = due[index] - nowSec
            if (sec < -Metro.DWELL || sec > MAX_ETA_SEC) return null
            val next = due.indexOfFirst { it != Track.NEVER && it >= nowSec - Metro.DWELL }
            return Arrival(t, sec.coerceAtLeast(0).toInt(), (index - next).coerceAtLeast(0))
        }
        val age = t.vehicle.ageSec(nowSec) ?: 0
        if (age > MAX_AGE_SEC) return null
        val left = t.line.stopAt[index] - t.meters
        if (left < -30) return null
        val drive = left.coerceAtLeast(0.0) / speed(t.vehicle)
        // Машина ехала и с момента отметки, но верим этому не больше двух минут: могла встать в пробке.
        val sec = (drive - age.coerceAtMost(120)).coerceAtLeast(0.0)
        if (sec > MAX_ETA_SEC) return null
        val next = t.line.nextStop(t.meters) ?: index
        return Arrival(t, sec.toInt(), (index - next).coerceAtLeast(0))
    }

    /** Метры в секунду: обычная для вида скорость, немного поправленная на то, как машина едет сейчас. */
    private fun speed(v: Vehicle): Double {
        val base = if (v.kind == Kind.BUS) 18.0 else 16.0
        val seen = v.speedKmh?.toDouble()?.coerceIn(8.0, 32.0) ?: base
        return (base * 0.7 + seen * 0.3) / 3.6
    }

    companion object {
        const val MAX_AGE_SEC = 600L
        const val MAX_ETA_SEC = 60 * 60
    }
}
