package com.gaifd.kyivtransport.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * Живые позиции транспорта с портала открытых данных Киева.
 * Набор: «Дані про місцезнаходження міського електричного та пасажирського автомобільного транспорту
 * в режимі реального часу» (data.kyivcity.gov.ua), ресурс vehiclePosition, стандарт GTFS Realtime.
 *
 * Описание на портале противоречит само себе («JSON, сжатый Protocol Buffers»), поэтому
 * разбираем оба варианта: по первому байту понимаем, что пришло.
 */
object Feed {
    const val REALTIME_URL = "http://193.23.225.214:732/api/realtime"
    const val SOURCE = "data.kyivcity.gov.ua · КП «Київпастранс»"

    class Result(
        val vehicles: List<Vehicle>,
        val format: String,
        val bytes: Int,
        val httpCode: Int,
        val feedTs: Long?,
        val preview: String,
    )

    class FeedException(message: String, val httpCode: Int, val preview: String) : Exception(message)

    fun fetch(): Result {
        val conn = URL(REALTIME_URL).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("Accept", "application/x-protobuf, application/json, */*")
        conn.setRequestProperty("User-Agent", "KyivTransport-Android")
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            var body = stream?.use { it.readBytes() } ?: ByteArray(0)
            // Некоторые серверы отдают gzip без заголовка — распакуем сами.
            if (body.size > 2 && body[0] == 0x1f.toByte() && body[1] == 0x8b.toByte()) {
                body = GZIPInputStream(body.inputStream()).use { gz ->
                    val out = ByteArrayOutputStream(); gz.copyTo(out); out.toByteArray()
                }
            }
            val preview = preview(body)
            if (code !in 200..299) throw FeedException("Сервер ответил $code", code, preview)
            if (body.isEmpty()) throw FeedException("Пустой ответ", code, preview)
            return parse(body, code, preview)
        } finally {
            conn.disconnect()
        }
    }

    fun parse(body: ByteArray, code: Int, preview: String): Result {
        val first = body.firstOrNull { it.toInt().toChar() !in " \t\r\n﻿" }?.toInt()?.toChar()
        val looksJson = first == '{' || first == '['
        if (looksJson) {
            val list = Json.parse(String(body, Charsets.UTF_8))
            return Result(list, "JSON", body.size, code, null, preview)
        }
        val pb = try {
            GtfsRt.parse(body)
        } catch (e: Exception) {
            throw FeedException("Не удалось разобрать ответ: ${e.message}", code, preview)
        }
        return Result(pb.first, "GTFS-RT (protobuf)", body.size, code, pb.second, preview)
    }

    private fun preview(b: ByteArray): String {
        val n = minOf(b.size, 240)
        val printable = (0 until n).count { val c = b[it].toInt() and 0xff; c in 32..126 || c >= 0xC0 || c == 10 }
        return if (n > 0 && printable > n * 0.85) {
            String(b, 0, n, Charsets.UTF_8)
        } else {
            (0 until minOf(n, 64)).joinToString(" ") { "%02x".format(b[it].toInt() and 0xff) }
        }
    }

    internal fun normTs(t: Long?): Long? = when {
        t == null || t <= 0 -> null
        t > 100_000_000_000L -> t / 1000 // пришли миллисекунды
        else -> t
    }

    internal fun build(
        vehicleId: String?, routeId: String?, label: String?, plate: String?,
        lat: Double?, lon: Double?, bearing: Double?, speedMs: Double?, ts: Long?, fallbackId: String,
    ): Vehicle? {
        if (lat == null || lon == null) return null
        if (lat == 0.0 && lon == 0.0) return null
        if (lat !in 44.0..53.0 || lon !in 22.0..41.0) return null // явно не Украина
        val kind = Kind.fromCode(routeId).let { if (it == Kind.OTHER) Kind.fromCode(vehicleId) else it }
        val route = label?.trim()?.takeIf { it.isNotEmpty() }
            ?: routeId?.trim()?.takeIf { it.isNotEmpty() }
            ?: "?"
        return Vehicle(
            id = vehicleId?.takeIf { it.isNotBlank() } ?: plate?.takeIf { it.isNotBlank() } ?: fallbackId,
            kind = kind,
            route = route,
            routeId = routeId,
            board = plate?.trim()?.takeIf { it.isNotEmpty() },
            lat = lat,
            lon = lon,
            bearing = bearing?.toFloat()?.takeIf { it.isFinite() && it != 0f },
            // Сервер Київпастрансу всегда шлёт 0 — такую скорость не показываем, считаем сами по перемещению.
            speedKmh = speedMs?.let { (it * 3.6).toFloat() }?.takeIf { it.isFinite() && it > 0.5f },
            ts = normTs(ts),
        )
    }
}

/** Минимальный разбор GTFS Realtime (protobuf) без библиотек: нужны только позиции машин. */
internal object GtfsRt {
    private class Pb(val b: ByteArray, var p: Int, val end: Int) {
        fun has() = p < end
        fun varint(): Long {
            var r = 0L
            var s = 0
            while (true) {
                if (p >= end) throw IllegalStateException("обрыв данных")
                val x = b[p++].toInt() and 0xff
                r = r or ((x and 0x7f).toLong() shl s)
                if (x and 0x80 == 0) return r
                s += 7
                if (s > 63) throw IllegalStateException("плохой varint")
            }
        }
        fun fixed32(): Int {
            if (p + 4 > end) throw IllegalStateException("обрыв данных")
            val v = (b[p].toInt() and 0xff) or ((b[p + 1].toInt() and 0xff) shl 8) or
                ((b[p + 2].toInt() and 0xff) shl 16) or ((b[p + 3].toInt() and 0xff) shl 24)
            p += 4
            return v
        }
        fun fixed64(): Long {
            val lo = fixed32().toLong() and 0xffffffffL
            val hi = fixed32().toLong() and 0xffffffffL
            return lo or (hi shl 32)
        }
        fun sub(): Pb {
            val len = varint().toInt()
            if (len < 0 || p + len > end) throw IllegalStateException("неверная длина")
            val s = Pb(b, p, p + len)
            p += len
            return s
        }
        fun str(): String {
            val s = sub()
            return String(b, s.p, s.end - s.p, Charsets.UTF_8)
        }
        fun skip(wt: Int) {
            when (wt) {
                0 -> varint()
                1 -> p += 8
                2 -> sub()
                5 -> p += 4
                else -> throw IllegalStateException("неизвестный тип поля $wt")
            }
        }
        /** Число с плавающей точкой: float (5), double (1) или, на всякий случай, целое (0). */
        fun num(wt: Int): Double? = when (wt) {
            5 -> java.lang.Float.intBitsToFloat(fixed32()).toDouble()
            1 -> java.lang.Double.longBitsToDouble(fixed64())
            0 -> varint().toDouble()
            else -> { skip(wt); null }
        }
    }

    /** Машины и время фида. */
    fun parse(bytes: ByteArray): Pair<List<Vehicle>, Long?> {
        val m = Pb(bytes, 0, bytes.size)
        val out = ArrayList<Vehicle>()
        var feedTs: Long? = null
        var n = 0
        while (m.has()) {
            val tag = m.varint().toInt()
            val f = tag ushr 3
            val wt = tag and 7
            when {
                f == 1 && wt == 2 -> feedTs = header(m.sub())
                f == 2 && wt == 2 -> entity(m.sub(), n++)?.let { out.add(it) }
                else -> m.skip(wt)
            }
        }
        return out to Feed.normTs(feedTs)
    }

    private fun header(h: Pb): Long? {
        var ts: Long? = null
        while (h.has()) {
            val tag = h.varint().toInt()
            if (tag ushr 3 == 3 && tag and 7 == 0) ts = h.varint() else h.skip(tag and 7)
        }
        return ts
    }

    private fun entity(e: Pb, index: Int): Vehicle? {
        var id: String? = null
        var v: Vehicle? = null
        while (e.has()) {
            val tag = e.varint().toInt()
            val f = tag ushr 3
            val wt = tag and 7
            when {
                f == 1 && wt == 2 -> id = e.str()
                f == 4 && wt == 2 -> v = vehiclePosition(e.sub(), id ?: "e$index")
                else -> e.skip(wt)
            }
        }
        return v
    }

    private fun vehiclePosition(vp: Pb, fallbackId: String): Vehicle? {
        var routeId: String? = null
        var lat: Double? = null
        var lon: Double? = null
        var bearing: Double? = null
        var speed: Double? = null
        var ts: Long? = null
        var vid: String? = null
        var label: String? = null
        var plate: String? = null
        while (vp.has()) {
            val tag = vp.varint().toInt()
            val f = tag ushr 3
            val wt = tag and 7
            when {
                f == 1 && wt == 2 -> { // TripDescriptor
                    val t = vp.sub()
                    while (t.has()) {
                        val tt = t.varint().toInt()
                        if (tt ushr 3 == 5 && tt and 7 == 2) routeId = t.str() else t.skip(tt and 7)
                    }
                }
                f == 2 && wt == 2 -> { // Position
                    val p = vp.sub()
                    while (p.has()) {
                        val pt = p.varint().toInt()
                        val pw = pt and 7
                        when (pt ushr 3) {
                            1 -> lat = p.num(pw)
                            2 -> lon = p.num(pw)
                            3 -> bearing = p.num(pw)
                            5 -> speed = p.num(pw)
                            else -> p.skip(pw)
                        }
                    }
                }
                f == 5 && wt == 0 -> ts = vp.varint()
                f == 8 && wt == 2 -> { // VehicleDescriptor
                    val d = vp.sub()
                    while (d.has()) {
                        val dt = d.varint().toInt()
                        val dw = dt and 7
                        when {
                            dt ushr 3 == 1 && dw == 2 -> vid = d.str()
                            dt ushr 3 == 2 && dw == 2 -> label = d.str()
                            dt ushr 3 == 3 && dw == 2 -> plate = d.str()
                            else -> d.skip(dw)
                        }
                    }
                }
                else -> vp.skip(wt)
            }
        }
        return Feed.build(vid, routeId, label, plate, lat, lon, bearing, speed, ts, fallbackId)
    }
}

/**
 * Разбор JSON любой разумной формы: ищем объекты с координатами,
 * остальные поля (маршрут, борт, скорость) собираем из них и вложенных объектов.
 */
internal object Json {
    fun parse(text: String): List<Vehicle> {
        val root: Any = if (text.trimStart().startsWith("[")) JSONArray(text) else JSONObject(text)
        val out = ArrayList<Vehicle>()
        walk(root, out, 0)
        return out
    }

    private val LAT = listOf("latitude", "lat")
    private val LON = listOf("longitude", "lon", "lng")

    private fun walk(node: Any?, out: MutableList<Vehicle>, depth: Int) {
        if (depth > 8) return
        when (node) {
            is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), out, depth + 1)
            is JSONObject -> {
                if (isVehicle(node)) {
                    extract(node, "j${out.size}")?.let { out.add(it) }
                    return
                }
                val keys = node.keys()
                while (keys.hasNext()) walk(node.opt(keys.next()), out, depth + 1)
            }
        }
    }

    private fun hasAny(o: JSONObject, names: List<String>) = names.any { n -> o.keys().asSequence().any { it.equals(n, true) } }

    private fun isVehicle(o: JSONObject): Boolean {
        val pos = o.keys().asSequence().firstOrNull { it.equals("position", true) }?.let { o.optJSONObject(it) }
        if (pos != null && hasAny(pos, LAT) && hasAny(pos, LON)) return true
        return hasAny(o, LAT) && hasAny(o, LON)
    }

    /** Все простые поля объекта и вложенных объектов; вложенные — приоритетнее (vehicle.id важнее id записи). */
    private fun flatten(o: JSONObject, out: MutableMap<String, Any>, depth: Int) {
        val own = ArrayList<Pair<String, Any>>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = o.opt(k)
            when {
                v is JSONObject && depth < 3 -> flatten(v, out, depth + 1)
                v == null || v == JSONObject.NULL || v is JSONArray -> {}
                else -> own.add(k.lowercase() to v)
            }
        }
        for ((k, v) in own) out.putIfAbsent(k, v)
    }

    private fun extract(o: JSONObject, fallbackId: String): Vehicle? {
        val m = HashMap<String, Any>()
        flatten(o, m, 0)
        fun s(vararg names: String) = names.firstNotNullOfOrNull { m[it]?.toString()?.takeIf { s -> s.isNotBlank() } }
        fun d(vararg names: String) = names.firstNotNullOfOrNull { m[it]?.toString()?.replace(',', '.')?.toDoubleOrNull() }
        return Feed.build(
            vehicleId = s("id", "vehicleid", "vehicle_id", "uid"),
            routeId = s("routeid", "route_id"),
            label = s("label", "route", "routename", "route_short_name"),
            plate = s("licenseplate", "license_plate", "board", "number", "boardnumber"),
            lat = d("latitude", "lat"),
            lon = d("longitude", "lon", "lng"),
            bearing = d("bearing", "direction", "course"),
            speedMs = d("speed"),
            ts = d("timestamp", "time", "ts")?.toLong(),
            fallbackId = fallbackId,
        )
    }
}
