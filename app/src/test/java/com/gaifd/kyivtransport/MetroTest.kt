package com.gaifd.kyivtransport

import com.gaifd.kyivtransport.data.Arrivals
import com.gaifd.kyivtransport.data.Kind
import com.gaifd.kyivtransport.data.ServiceTime
import com.gaifd.kyivtransport.data.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MetroTest {
    private val metro = Fake.net.metro!!
    private fun at(s: String) = LocalDateTime.parse(s).atZone(ZoneId.of("Europe/Kiev")).toEpochSecond()

    private fun station(line: String, name: String) = metro.line(line)!!.route.dirs[0].stops.first { it.name == name }

    /** Когда поезда линии в этом направлении отправляются с начальной за весь день. */
    private fun phases(line: String, dir: Int, day: String): List<Long> {
        val out = sortedSetOf<Long>()
        var t = at("${day}T05:00")
        repeat(20 * 60) {
            metro.at(t).running.filter { it.route.number == line && it.line.dir == dir }.forEach { out.add(it.due!![1]) }
            t += 60
        }
        return out.toList()
    }

    @Test fun threeLines() {
        assertEquals(listOf("М1", "М2", "М3"), metro.lines.map { it.route.number })
        assertEquals(listOf(18, 18, 16), metro.lines.map { it.route.dirs[0].stops.size })
        for (l in metro.lines) for (d in l.dirs) for (i in 1 until d.line.stops.size) {
            assertTrue("${l.name} $i", d.line.stopAt[i] > d.line.stopAt[i - 1] + 300)
        }
        assertEquals(Kind.METRO, Fake.net.find("4:М1")!!.kind)
        assertTrue("станции есть среди остановок", Fake.net.served.any { it.metro && it.name == "Хрещатик" })
    }

    @Test fun nightIsEmptyAndLastTrainIsExact() {
        assertTrue(metro.at(at("2026-12-22T03:30")).running.isEmpty())
        // Последний с «Академмістечка» в 23:30:00, с «Хрещатика» — 23:52:05.
        val t = at("2026-12-22T23:45")
        val last = metro.at(t).running.filter { it.route.number == "М1" && it.line.dir == 0 }.minByOrNull { it.meters }!!
        val i = last.line.stops.indexOfFirst { it.name == "Хрещатик" }
        assertEquals(at("2026-12-22T23:52:05") - 25, last.due!![i])
        // После полуночи он ещё едет.
        assertTrue(metro.at(at("2026-12-23T00:03")).running.any { it.vehicle.id == last.vehicle.id })
    }

    @Test fun intervalsMatchCity() {
        // М1 в будни с 8 до 9: от 4:00 до 3:00.
        val a = phases("М1", 0, "2026-12-22")
        val rush = a.filter { it in at("2026-12-22T08:05")..at("2026-12-22T08:55") }.zipWithNext { x, y -> y - x }
        assertTrue("$rush", rush.isNotEmpty() && rush.all { it in 165..260 })
        val sunday = phases("М1", 0, "2026-12-20")
        assertTrue("в выходной реже: ${sunday.size} и ${a.size}", sunday.size < a.size * 0.8)
    }

    /** Южный мост закрыт: между «Видубичі» и «Славутич» поездов нет, на левом берегу графика нет. */
    @Test fun noTrainsOverClosedBridge() {
        val l = metro.line("М3")!!
        assertNotNull(l.note)
        for (min in 0..60 * 18 step 7) {
            val now = metro.at(at("2026-12-22T06:00") + min * 60)
            for (t in now.running.filter { it.route.number == "М3" }) {
                val stop = t.line.stops.indexOfFirst { it.name == "Видубичі" }
                val m = t.line.stopAt[stop]
                assertTrue(if (t.line.dir == 0) t.meters <= m + 1 else t.meters >= m - 1)
                assertEquals(Track.NEVER, t.due!![t.line.stops.indexOfFirst { it.name == "Позняки" }])
            }
            val arr = Arrivals(now.running, now.waiting)
            assertTrue(arr.at(station("М3", "Позняки"), at("2026-12-22T06:00") + min * 60).isEmpty())
        }
    }

    @Test fun trainsRunSmoothlyAndArriveOnTime() {
        val t0 = at("2026-12-22T14:00")
        val id = metro.at(t0).running.filter { it.route.number == "М2" }.minByOrNull { Math.abs(it.meters - 4500) }!!.vehicle.id
        var prev = -1.0
        for (s in 0..600) {
            val t = metro.at(t0 + s).running.first { it.vehicle.id == id }
            if (prev >= 0) assertTrue("скачок ${t.meters - prev} м", t.meters - prev in 0.0..30.0)
            prev = t.meters
            t.due!!.forEachIndexed { i, d -> if (d == t0 + s) assertEquals(t.line.stopAt[i], t.meters, 1.0) }
        }
    }

    @Test fun stationShowsBothDirectionsIncludingTrainsNotYetOut() {
        val t = at("2026-12-22T14:00")
        val now = metro.at(t)
        val arr = Arrivals(now.running, now.waiting)
        assertEquals(setOf("Лісова", "Академмістечко"), arr.at(station("М1", "Хрещатик"), t).map { it.track.line.head }.toSet())
        val terminal = arr.at(station("М1", "Академмістечко"), t)
        assertTrue(terminal.isNotEmpty() && terminal.first().seconds < 8 * 60)
    }

    @Test fun dayEndsAfterMidnight() {
        // 00:30 понедельника — это ещё воскресенье, 04:00 — уже понедельник.
        assertTrue(ServiceTime.of(at("2026-12-21T00:30")).rest)
        assertTrue(!ServiceTime.of(at("2026-12-21T04:00")).rest)
    }
}
