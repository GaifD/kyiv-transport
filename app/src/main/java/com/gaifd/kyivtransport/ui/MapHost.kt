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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gaifd.kyivtransport.data.Prefs
import com.gaifd.kyivtransport.data.Stop
import com.gaifd.kyivtransport.data.Vehicle
import org.osmdroid.events.DelayedMapListener
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.util.BoundingBox
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView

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

/** Что показать на карте. */
class MapContent(
    val vehicles: List<Vehicle>,
    val stops: List<Stop>,
    val routes: List<RouteOverlay.Item> = emptyList(),
    val selectedVehicle: String? = null,
    val selectedStop: Stop? = null,
    /** Показан маршрут — чужие остановки не рисуем. */
    val routeStops: Set<Stop>? = null,
)

@Composable
fun MapHost(
    prefs: Prefs,
    light: Boolean,
    layer: MapLayer,
    content: MapContent,
    onVehicle: (Vehicle) -> Unit,
    onStop: (Stop?) -> Unit,
    onMoved: () -> Unit,
    onReady: (MapView, Camera) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
) {
    val ctx = LocalContext.current
    val vehicleTap by rememberUpdatedState(onVehicle)
    val stopTap by rememberUpdatedState(onStop)
    val moved by rememberUpdatedState(onMoved)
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
            addMapListener(DelayedMapListener(object : MapListener {
                override fun onScroll(event: ScrollEvent?): Boolean { moved(); return false }
                override fun onZoom(event: ZoomEvent?): Boolean { moved(); return false }
            }, 250))
        }
    }
    val camera = remember { Camera(mapView) }
    // Порядок слоёв: линии, остановки, машины.
    val routes = remember { RouteOverlay(mapView).also { mapView.overlays.add(it) } }
    val stops = remember { StopOverlay(mapView) { stopTap(it) }.also { mapView.overlays.add(it) } }
    val vehicles = remember { VehicleOverlay(mapView) { vehicleTap(it) }.also { mapView.overlays.add(it) } }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> { mapView.onResume(); resume() }
                Lifecycle.Event.ON_PAUSE -> {
                    mapView.onPause()
                    if (mapView.height > 0) {
                        val c = camera.center
                        prefs.lat = c.latitude
                        prefs.lon = c.longitude
                        prefs.zoom = mapView.zoomLevelDouble
                    }
                    pause()
                }
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onReady(mapView, camera)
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
            // Цвет, пока плитки не загрузились.
            mv.overlayManager.tilesOverlay.loadingBackgroundColor = if (light) 0xFFEFF1F4.toInt() else 0xFF1B212B.toInt()
            mv.overlayManager.tilesOverlay.loadingLineColor = if (light) 0xFFE6E9ED.toInt() else 0xFF212834.toInt()
            // Тёмный фильтр есть у всех подложек, кроме спутника: на нём подписи светлые.
            val lightInk = light && layer.recolor
            routes.items = content.routes
            routes.light = lightInk
            stops.stops = content.stops
            stops.selected = content.selectedStop
            stops.only = content.routeStops
            stops.light = lightInk
            vehicles.vehicles = content.vehicles
            vehicles.selectedId = content.selectedVehicle
            vehicles.light = lightInk
            mv.invalidate()
        },
    )
}
