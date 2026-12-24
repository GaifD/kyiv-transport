package com.gaifd.kyivtransport.data

import android.content.Context

/** Настройки и избранное. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    private fun set(key: String) = sp.getStringSet(key, emptySet())!!.toSet()

    /** Избранные маршруты: ключи «вид:номер». */
    var favorites: Set<String>
        get() = set("fav")
        set(v) = sp.edit().putStringSet("fav", v).apply()

    /** Избранные остановки: ключи Stop.key. */
    var favoriteStops: Set<String>
        get() = set("fav_stops")
        set(v) = sp.edit().putStringSet("fav_stops", v).apply()

    var hiddenKinds: Set<String>
        get() = set("hidden_kinds")
        set(v) = sp.edit().putStringSet("hidden_kinds", v).apply()

    /** На карте только избранные маршруты. */
    var onlyMine: Boolean
        get() = sp.getBoolean("only_mine", false)
        set(v) = sp.edit().putBoolean("only_mine", v).apply()

    /** Линии, показанные в режиме метро. */
    var metroLines: Set<String>
        get() = sp.getStringSet("metro_lines", setOf("М1", "М2", "М3"))!!.toSet()
        set(v) = sp.edit().putStringSet("metro_lines", v).apply()

    /** Когда последний раз проверяли свежие маршруты и метка скачанного файла. */
    var routesCheckedAt: Long
        get() = sp.getLong("routes_checked", 0)
        set(v) = sp.edit().putLong("routes_checked", v).apply()

    var routesEtag: String
        get() = sp.getString("routes_etag", "")!!
        set(v) = sp.edit().putString("routes_etag", v).apply()

    /** Эту версию просили не предлагать на карте (в настройках она остаётся). */
    var skippedVersion: Int
        get() = sp.getInt("skipped_version", 0)
        set(v) = sp.edit().putInt("skipped_version", v).apply()

    var lat: Double
        get() = sp.getFloat("lat", 50.4501f).toDouble()
        set(v) = sp.edit().putFloat("lat", v.toFloat()).apply()

    var lon: Double
        get() = sp.getFloat("lon", 30.5234f).toDouble()
        set(v) = sp.edit().putFloat("lon", v.toFloat()).apply()

    var zoom: Double
        get() = sp.getFloat("zoom", 15.5f).toDouble()
        set(v) = sp.edit().putFloat("zoom", v.toFloat()).apply()

    /** Подложка карты (номер в MapLayer). */
    var layer: Int
        get() = sp.getInt("layer", 0)
        set(v) = sp.edit().putInt("layer", v).apply()

    /** Тема: 0 — как в системе, 1 — тёмная, 2 — светлая. */
    var theme: Int
        get() = sp.getInt("theme_v2", 0)
        set(v) = sp.edit().putInt("theme_v2", v).apply()
}
