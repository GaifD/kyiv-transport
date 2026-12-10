package com.gaifd.kyivtransport.data

/** Вид транспорта. В данных КП «Київпастранс» первая цифра кода: 1 — трамвай, 2 — троллейбус, 3 — автобус. */
enum class Kind(val code: Int, val title: String, val plural: String, val color: Int) {
    TRAM(1, "Трамвай", "Трамваи", 0xFFF2685E.toInt()),
    TROLLEY(2, "Троллейбус", "Троллейбусы", 0xFF4C9AFF.toInt()),
    BUS(3, "Автобус", "Автобусы", 0xFF3FD07A.toInt()),
    OTHER(0, "Транспорт", "Другое", 0xFF8C9DA6.toInt());

    companion object {
        fun fromCode(s: String?): Kind = when (s?.trim()?.firstOrNull()) {
            '1' -> TRAM
            '2' -> TROLLEY
            '3' -> BUS
            else -> OTHER
        }
    }
}

data class Vehicle(
    val id: String,
    val kind: Kind,
    /** Номер маршрута, как его видят пассажиры («5», «114», «6Т»). */
    val route: String,
    val routeId: String?,
    /** Бортовой номер. */
    val board: String?,
    val lat: Double,
    val lon: Double,
    /** Направление в градусах, если есть (по словам Київпастрансу, часто отсутствует). */
    val bearing: Float?,
    /** Скорость в км/ч, если есть. */
    val speedKmh: Float?,
    /** Время последней отметки, секунды Unix. */
    val ts: Long?,
) {
    /** Ключ маршрута: один номер может быть и у трамвая, и у автобуса. */
    val routeKey: String get() = "${kind.code}:$route"

    fun ageSec(nowSec: Long): Long? = ts?.let { (nowSec - it).coerceAtLeast(0) }
}

/** Маршрут из ключа: вид + номер. */
data class RouteRef(val kind: Kind, val route: String) {
    val key: String get() = "${kind.code}:$route"

    companion object {
        fun parse(key: String): RouteRef? {
            val i = key.indexOf(':')
            if (i <= 0) return null
            val kind = Kind.entries.firstOrNull { it.code.toString() == key.substring(0, i) } ?: return null
            return RouteRef(kind, key.substring(i + 1))
        }
    }
}
