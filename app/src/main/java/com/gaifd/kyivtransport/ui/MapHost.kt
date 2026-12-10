package com.gaifd.kyivtransport.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gaifd.kyivtransport.data.Prefs
import com.gaifd.kyivtransport.data.Vehicle
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay

/** Плитки CARTO на данных OpenStreetMap: тёмные и светлые, ключ не нужен. */
private fun cartoTiles(name: String, style: String) = XYTileSource(
    name, 0, 20, 256, "@2x.png",
    arrayOf(
        "https://a.basemaps.cartocdn.com/$style/",
        "https://b.basemaps.cartocdn.com/$style/",
        "https://c.basemaps.cartocdn.com/$style/",
    ),
    "© OpenStreetMap © CARTO",
)

private val DARK_TILES = cartoTiles("CartoDark", "dark_all")
private val LIGHT_TILES = cartoTiles("CartoVoyager", "rastertiles/voyager")

@Composable
fun MapHost(
    prefs: Prefs,
    light: Boolean,
    vehicles: List<Vehicle>,
    selectedId: String?,
    onTap: (Vehicle?) -> Unit,
    onReady: (MapView) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
) {
    val ctx = LocalContext.current
    val accent = C.accent.toArgb()
    val tap by rememberUpdatedState(onTap)
    val pause by rememberUpdatedState(onPause)
    val resume by rememberUpdatedState(onResume)

    val mapView = remember {
        MapView(ctx).apply {
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 10.0
            maxZoomLevel = 19.5
            // Не даём улететь далеко от Киева.
            setScrollableAreaLimitDouble(BoundingBox(50.80, 31.15, 50.15, 29.95))
            controller.setZoom(prefs.zoom)
            controller.setCenter(GeoPoint(prefs.lat, prefs.lon))
            overlays.add(CopyrightOverlay(ctx))
        }
    }
    val overlay = remember { VehicleOverlay(mapView) { tap(it) }.also { mapView.overlays.add(it) } }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> { mapView.onResume(); resume() }
                Lifecycle.Event.ON_PAUSE -> {
                    mapView.onPause()
                    val c = mapView.mapCenter
                    prefs.lat = c.latitude
                    prefs.lon = c.longitude
                    prefs.zoom = mapView.zoomLevelDouble
                    pause()
                }
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onReady(mapView)
        onDispose {
            lifecycle.removeObserver(obs)
            mapView.onDetach()
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = Modifier.fillMaxSize(),
        update = { mv ->
            val src = if (light) LIGHT_TILES else DARK_TILES
            if (mv.tileProvider.tileSource.name() != src.name()) mv.setTileSource(src)
            overlay.vehicles = vehicles
            overlay.selectedId = selectedId
            overlay.accent = accent
            overlay.light = light
            mv.invalidate()
        },
    )
}
