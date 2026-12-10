package com.gaifd.kyivtransport.ui

import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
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
    OSM("OpenStreetMap", true),
    GOOGLE("Google", true),
    GOOGLE_HYBRID("Google спутник", false);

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

/** Значок «слои» (как в Material). */
val LayersIcon: ImageVector = ImageVector.Builder("layers", 24.dp, 24.dp, 24f, 24f).apply {
    addPath(
        PathParser().parsePathString(
            "M11.99,18.54l-7.37,-5.73L3,14.07l9,7 9,-7 -1.63,-1.27 -7.38,5.74zM12,16l7.36,-5.73L21,9l-9,-7 -9,7 1.63,1.27L12,16z"
        ).toNodes(),
        fill = SolidColor(androidx.compose.ui.graphics.Color.Black),
    )
}.build()
