package com.gaifd.kyivtransport.data

/**
 * Поиск по маршрутам и остановкам. Названия украинские, а набирают и по-русски,
 * поэтому буквы приводим к общим, а если ничего не нашлось — сравниваем по согласным.
 */
class Search(private val net: Network) {
    class Found(val routes: List<RouteInfo>, val stops: List<Stop>)

    private class Entry(val stop: Stop, val words: List<String>, val bones: List<String>)

    private val entries = net.served.map { s -> words(s.name).let { w -> Entry(s, w, w.map(::bones)) } }

    fun find(query: String, lat: Double, lon: Double): Found {
        val q = words(query)
        if (q.isEmpty()) return Found(emptyList(), emptyList())
        val number = query.trim().lowercase().replace(" ", "").replace('m', 'м')
        val routes = net.routes.filter { it.number.lowercase().startsWith(number) }
            .sortedWith(compareBy<RouteInfo> { !it.number.equals(number, true) }.thenBy(routeOrder) { it.number }.thenBy { it.kind.ordinal })

        var hits = entries.filter { e -> q.all { w -> e.words.any { it.startsWith(w) } } }
        if (hits.isEmpty()) {
            val b = q.map(::bones).filter { it.length >= 3 }
            if (b.isNotEmpty()) hits = entries.filter { e -> b.all { w -> e.bones.any { it.startsWith(w) } } }
        }
        val stops = hits.map { it.stop }
            .sortedWith(compareBy<Stop> { words(it.name).firstOrNull()?.startsWith(q.first()) != true }.thenBy { it.distanceTo(lat, lon) })
            .take(60)
        return Found(routes, stops)
    }

    companion object {
        private val SAME = mapOf(
            'і' to 'и', 'ї' to 'и', 'ы' to 'и', 'й' to 'и', 'є' to 'е', 'э' to 'е', 'ё' to 'е', 'ґ' to 'г', 'щ' to 'ш',
        )
        private const val DROP = "'’ʼ`ьъ"

        internal fun words(s: String): List<String> = buildString {
            for (ch in s.lowercase()) when {
                ch in DROP -> {}
                ch.isLetterOrDigit() -> append(SAME[ch] ?: ch)
                else -> append(' ')
            }
        }.split(' ').filter { it.isNotEmpty() }

        /** «Лукьяновская» и «Лук'янівська» → «лкнвск». */
        internal fun bones(w: String): String = w.filter { it !in "аеиоуюя" }
    }
}

/** Сортировка маршрутов: сначала по числу, потом по буквам («6», «6Т», «11», «114»). */
val routeOrder = Comparator<String> { a, b ->
    val na = a.takeWhile { it.isDigit() }.toIntOrNull() ?: Int.MAX_VALUE
    val nb = b.takeWhile { it.isDigit() }.toIntOrNull() ?: Int.MAX_VALUE
    if (na != nb) na.compareTo(nb) else a.compareTo(b)
}

val routeKeyOrder = Comparator<String> { a, b ->
    val ra = RouteRef.parse(a)
    val rb = RouteRef.parse(b)
    if (ra == null || rb == null) a.compareTo(b)
    else if (ra.kind != rb.kind) ra.kind.ordinal.compareTo(rb.kind.ordinal)
    else routeOrder.compare(ra.route, rb.route)
}
