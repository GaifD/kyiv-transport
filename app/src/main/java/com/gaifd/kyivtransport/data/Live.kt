package com.gaifd.kyivtransport.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** Что сейчас известно о транспорте. */
data class LiveState(
    val vehicles: List<Vehicle> = emptyList(),
    /** Когда последний раз успешно получили данные (мс). */
    val updatedAt: Long = 0L,
    val loading: Boolean = false,
    val error: String? = null,
    val debug: Debug? = null,
)

/** Для экрана «Что приходит от сервера» — пока проверяем, как живёт городской API. */
data class Debug(
    val at: Long,
    val url: String,
    val ok: Boolean,
    val httpCode: Int,
    val format: String,
    val bytes: Int,
    val count: Int,
    val feedTs: Long?,
    val ms: Long,
    val message: String?,
    val preview: String,
    val withTs: Int,
    val withSpeed: Int,
    val withBearing: Int,
    val kinds: Map<Kind, Int>,
)

object Live {
    /** Последняя отметка каждой машины: по двум подряд считаем среднюю скорость и курс, если сервер его не прислал. */
    private class Mark(val lat: Double, val lon: Double, val ts: Long, val speed: Float?, val course: Float?)
    private var marks = HashMap<String, Mark>()

    internal fun track(list: List<Vehicle>): List<Vehicle> {
        val next = HashMap<String, Mark>(list.size * 2)
        val out = list.map { v ->
            val prev = marks[v.id]
            val ts = v.ts
            if (ts == null) {
                prev?.let { next[v.id] = it }
                return@map v
            }
            val mark = when {
                prev == null -> Mark(v.lat, v.lon, ts, null, null)
                ts <= prev.ts -> prev
                else -> {
                    val dt = (ts - prev.ts).toDouble()
                    val dx = (v.lon - prev.lon) * RouteLine.MX
                    val dy = (v.lat - prev.lat) * RouteLine.MY
                    val dist = Math.hypot(dx, dy)
                    // Отметки бывают раз в минуту-две: дальше 6 минут или неправдоподобно быстро — не считаем.
                    val speed = if (dt in 5.0..360.0) (dist / dt * 3.6).toFloat().takeIf { it < 90f } else null
                    val course = if (dist > 40 && speed != null) ((Math.toDegrees(Math.atan2(dx, dy)) + 360) % 360).toFloat()
                    else prev.course
                    Mark(v.lat, v.lon, ts, speed, course)
                }
            }
            next[v.id] = mark
            v.copy(speedKmh = v.speedKmh ?: mark.speed, bearing = v.bearing ?: mark.course)
        }
        marks = next
        return out
    }

    private val _state = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = _state

    /** Для тестов: показать готовое состояние без сети. */
    internal fun show(state: LiveState) { _state.value = state }

    suspend fun refresh() {
        _state.value = _state.value.copy(loading = true)
        val started = System.currentTimeMillis()
        val r = withContext(Dispatchers.IO) { runCatching { Feed.fetch() } }
        val ms = System.currentTimeMillis() - started
        r.onSuccess { res ->
            // Одна машина — одна точка: если вдруг пришли дубли, берём свежую отметку.
            val list = track(
                res.vehicles
                    .groupBy { it.id }
                    .map { (_, v) -> v.maxBy { it.ts ?: 0L } }
            )
            _state.value = LiveState(
                vehicles = list,
                updatedAt = System.currentTimeMillis(),
                loading = false,
                error = null,
                debug = Debug(
                    at = System.currentTimeMillis(), url = Feed.REALTIME_URL, ok = true,
                    httpCode = res.httpCode, format = res.format, bytes = res.bytes, count = list.size,
                    feedTs = res.feedTs, ms = ms, message = null, preview = res.preview,
                    withTs = list.count { it.ts != null },
                    withSpeed = list.count { (it.speedKmh ?: 0f) > 0f },
                    withBearing = list.count { it.bearing != null },
                    kinds = list.groupingBy { it.kind }.eachCount(),
                ),
            )
        }.onFailure { e ->
            val fe = e as? Feed.FeedException
            val msg = when {
                fe != null -> fe.message ?: "Ошибка"
                e is java.net.UnknownHostException -> "Нет интернета"
                e is java.net.SocketTimeoutException -> "Сервер не отвечает"
                e is java.net.ConnectException -> "Не удалось подключиться к серверу"
                else -> e.message ?: e.javaClass.simpleName
            }
            _state.value = _state.value.copy(
                loading = false,
                error = msg,
                debug = Debug(
                    at = System.currentTimeMillis(), url = Feed.REALTIME_URL, ok = false,
                    httpCode = fe?.httpCode ?: -1, format = "—", bytes = 0, count = 0, feedTs = null,
                    ms = ms, message = "${e.javaClass.simpleName}: ${e.message}", preview = fe?.preview ?: "",
                    withTs = 0, withSpeed = 0, withBearing = 0, kinds = emptyMap(),
                ),
            )
        }
    }
}

