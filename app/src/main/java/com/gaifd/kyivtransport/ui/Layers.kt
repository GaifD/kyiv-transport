package com.gaifd.kyivtransport.ui

import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.MapTileIndex

/**
 * Подложки карты.
 * Google — так же, как в приложении «Карты и маршруты»: плитки напрямую, без ключа.
 * Для себя работает, но это в обход правил Google — в Google Play с этим не выйти.
 */
enum class MapLayer(val title: String, val recolor: Boolean) {
    OSM("Схема", true),
    GOOGLE("Google", true),
    GOOGLE_HYBRID("Спутник", false);

    val source: ITileSource
        get() = when (this) {
            OSM -> TileSourceFactory.MAPNIK
            GOOGLE -> GoogleTiles("GoogleRoad", "m")
            GOOGLE_HYBRID -> GoogleTiles("GoogleHybrid", "y")
        }

    companion object {
        fun of(i: Int) = entries.getOrElse(i) { OSM }
    }
}

private class GoogleTiles(name: String, private val lyrs: String) : OnlineTileSourceBase(
    name, 0, 20, 256, ".png",
    arrayOf("https://mt0.google.com", "https://mt1.google.com", "https://mt2.google.com", "https://mt3.google.com"),
    "© Google",
) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val x = MapTileIndex.getX(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        val z = MapTileIndex.getZoom(pMapTileIndex)
        return "$baseUrl/vt/lyrs=$lyrs&hl=uk&x=$x&y=$y&z=$z&scale=2"
    }
}
