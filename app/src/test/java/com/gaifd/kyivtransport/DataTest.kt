package com.gaifd.kyivtransport

import com.gaifd.kyivtransport.data.Arrivals
import com.gaifd.kyivtransport.data.Kind
import com.gaifd.kyivtransport.data.Live
import com.gaifd.kyivtransport.data.Search
import com.gaifd.kyivtransport.data.Vehicle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataTest {
    private val net = Fake.net
    private val now = 1_800_000_000L

    @Test fun stopsAreOrderedAlongLines() {
        for (r in net.routes) for (l in r.dirs) {
            for (i in 1 until l.stops.size) assertTrue("${r.id}/${l.dir} #$i", l.stopAt[i] >= l.stopAt[i - 1])
        }
    }

    /** Главная жалоба: остановок не было. На каждое направление с точной линией — хотя бы одна на 1,5 км. */
    @Test fun routesHaveEnoughStops() {
        val poor = net.routes.flatMap { r -> r.dirs.map { r to it } }
            .filter { (_, l) -> l.length / (l.stops.size - 1).coerceAtLeast(1) > 1500 }
        val all = net.routes.sumOf { it.dirs.size }
        assertTrue("редкие остановки: " + poor.joinToString { "${it.first.id}/${it.second.dir}" }, poor.size < all * 0.1)
    }

    @Test fun vehiclesLandOnTheirLines() {
        val v = Fake.vehicles(now)
        val tracks = v.mapNotNull { net.locate(it) }
        assertEquals(v.size, tracks.size)
        assertTrue(tracks.all { it.route.id == it.vehicle.routeId })
    }

    @Test fun etaGrowsAndPassedStopsAreSkipped() {
        val l = net.routes.flatMap { it.dirs }.first { it.stops.size > 10 }
        val r = net.routes.first { l in it.dirs }
        val (la, lo) = l.pointAt(l.stopAt[4] + 60)
        val v = Fake.vehicles(now).first().copy(
            id = "x", kind = r.kind, route = r.number, routeId = r.id, lat = la, lon = lo,
            bearing = l.project(la, lo).heading.toFloat(), ts = now,
        )
        val t = net.locate(v)!!
        assertSame(l, t.line)
        val a = Arrivals(listOf(t))
        assertNull(a.eta(t, 3, now))
        val times = (5 until l.stops.size).mapNotNull { a.eta(t, it, now)?.seconds }
        assertEquals(times.sorted(), times)
        assertEquals(0, a.eta(t, 5, now)!!.stopsLeft)
        assertNull("старая отметка", a.eta(t, 6, now + 700))
        assertTrue(a.at(l.stops[7], now).any { it.track.vehicle.id == "x" })
    }

    private fun car(kind: Kind, board: String?) = net.fleet.of(Vehicle("x", kind, "1", null, board, 50.4, 30.5, null, null, null))

    @Test fun modelByBoardNumber() {
        val maz = car(Kind.BUS, "4664")!!
        assertEquals("МАЗ-215", maz.name)
        assertTrue(maz.lowFloor && maz.articulated)
        assertEquals(2020, maz.year)
        // Борт 4201 есть и у троллейбуса, и у автобуса — это разные машины.
        assertEquals("PTS T12309", car(Kind.TROLLEY, "4201")!!.name)
        assertEquals("МАЗ-107", car(Kind.BUS, "4201")!!.name)
        // В реестре «027», в потоке машин «27».
        assertEquals("Tatra T6B5", car(Kind.TRAM, "27")!!.name)
        assertNull(car(Kind.BUS, "99999"))
        assertNull(car(Kind.BUS, null))
    }

    @Test fun searchUnderstandsRussian() {
        val s = Search(net)
        fun top(q: String) = s.find(q, 50.45, 30.52).stops.map { it.name }
        assertTrue(top("лукьяновская").toString(), top("лукьяновская").any { "Лук" in it })
        assertTrue(top("майдан").isNotEmpty())
        assertEquals("11", s.find("11", 50.45, 30.52).routes.first().number)
        assertTrue(top("щщщщ").isEmpty())
    }

    @Test fun favouriteStopSurvivesSmallMove() {
        val s = net.served[10]
        assertSame(s, net.stopByKey(s.key))
        assertNotNull(net.stopByKey("${s.name}|${s.lat + 0.0002}|${s.lon}"))
        assertNull(net.stopByKey("мусор"))
    }

    @Test fun speedAndCourseFromTwoMarks() {
        val v = Fake.vehicles(now).first().copy(id = "s", speedKmh = null, bearing = null, ts = now)
        Live.track(listOf(v))
        val next = Live.track(listOf(v.copy(lat = v.lat + 0.003, ts = now + 60))).single()
        assertEquals(20f, next.speedKmh!!, 1f)
        assertEquals(0f, next.bearing!!, 1f)
    }
}
