package com.gaifd.kyivtransport.ui

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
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
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay

/**
 * Карта OpenStreetMap (ключ не нужен). Для тёмной темы те же плитки перекрашиваем:
 * почти без цвета и инвертируем — получается тёмная карта со светлыми улицами.
 */
private val DARK_FILTER = ColorMatrixColorFilter(
    ColorMatrix().apply {
        setSaturation(0.15f)
        postConcat(
            ColorMatrix(
                floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f,
                )
            )
        )
        // Чуть темнее и холоднее — под фон приложения.
        postConcat(
            ColorMatrix(
                floatArrayOf(
                    0.80f, 0f, 0f, 0f, 0f,
                    0f, 0.86f, 0f, 0f, 4f,
                    0f, 0f, 0.90f, 0f, 8f,
                    0f, 0f, 0f, 1f, 0f,
                )
            )
        )
    }
)

@Composable
fun MapHost(
    prefs: Prefs,
    light: Boolean,
    layer: MapLayer,
    vehicles: List<Vehicle>,
    routeItems: List<RouteOverlay.Item>,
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
            setTileSource(layer.source)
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
    // Порядок слоёв: линии маршрутов под машинами.
    val routeOverlay = remember { RouteOverlay(mapView).also { mapView.overlays.add(it) } }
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
            if (mv.tileProvider.tileSource.name() != layer.source.name()) mv.setTileSource(layer.source)
            mv.overlayManager.tilesOverlay.setColorFilter(if (light || !layer.recolor) null else DARK_FILTER)
            routeOverlay.items = routeItems
            routeOverlay.light = light
            overlay.vehicles = vehicles
            overlay.selectedId = selectedId
            overlay.accent = accent
            overlay.light = light
            mv.invalidate()
        },
    )
}
