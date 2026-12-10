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
    private val _state = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = _state

    suspend fun refresh() {
        _state.value = _state.value.copy(loading = true)
        val started = System.currentTimeMillis()
        val r = withContext(Dispatchers.IO) { runCatching { Feed.fetch() } }
        val ms = System.currentTimeMillis() - started
        r.onSuccess { res ->
            // Одна машина — одна точка: если вдруг пришли дубли, берём свежую отметку.
            val list = res.vehicles
                .groupBy { it.id }
                .map { (_, v) -> v.maxBy { it.ts ?: 0L } }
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

/** Настройки и избранное. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    var favorites: Set<String>
        get() = sp.getStringSet("fav", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("fav", v).apply()

    var hiddenKinds: Set<String>
        get() = sp.getStringSet("hidden_kinds", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("hidden_kinds", v).apply()

    var lat: Double
        get() = sp.getFloat("lat", 50.4501f).toDouble()
        set(v) = sp.edit().putFloat("lat", v.toFloat()).apply()

    var lon: Double
        get() = sp.getFloat("lon", 30.5234f).toDouble()
        set(v) = sp.edit().putFloat("lon", v.toFloat()).apply()

    var zoom: Double
        get() = sp.getFloat("zoom", 12f).toDouble()
        set(v) = sp.edit().putFloat("zoom", v.toFloat()).apply()

    /** Подложка карты (номер в MapLayer). */
    var layer: Int
        get() = sp.getInt("layer", 0)
        set(v) = sp.edit().putInt("layer", v).apply()

    /** Тема: 0 — как в системе, 1 — тёмная, 2 — светлая. */
    var theme: Int
        get() = sp.getInt("theme", 0)
        set(v) = sp.edit().putInt("theme", v).apply()
}
