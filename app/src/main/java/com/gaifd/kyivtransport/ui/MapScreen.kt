package com.gaifd.kyivtransport.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.gaifd.kyivtransport.BuildConfig
import com.gaifd.kyivtransport.data.Debug
import com.gaifd.kyivtransport.data.Feed
import com.gaifd.kyivtransport.data.Kind
import com.gaifd.kyivtransport.data.Live
import com.gaifd.kyivtransport.data.Prefs
import com.gaifd.kyivtransport.data.RouteRef
import com.gaifd.kyivtransport.data.Routes
import com.gaifd.kyivtransport.data.Heading
import com.gaifd.kyivtransport.data.Vehicle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(prefs: Prefs, theme: Int, onTheme: (Int) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current.density
    val live by Live.state.collectAsState()

    var favorites by remember { mutableStateOf(prefs.favorites) }
    var hidden by remember { mutableStateOf(prefs.hiddenKinds) }
    var query by remember { mutableStateOf("") }
    var focus by remember { mutableStateOf<String?>(null) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var showRoutes by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    var mapRef by remember { mutableStateOf<MapView?>(null) }
    var myLoc by remember { mutableStateOf<MyLocationNewOverlay?>(null) }
    var locOn by remember { mutableStateOf(false) }
    var layer by remember { mutableStateOf(MapLayer.of(prefs.layer)) }
    var showLayers by remember { mutableStateOf(false) }

    // Часы для «N с назад».
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { delay(1000); now = System.currentTimeMillis() }
    }
    val nowSec = now / 1000

    val all = live.vehicles
    val visible = remember(all, hidden, query, focus) {
        val q = query.trim()
        all.filter { v ->
            v.kind.code.toString() !in hidden &&
                (focus == null || v.routeKey == focus) &&
                (q.isEmpty() || v.route.equals(q, true) || v.route.startsWith(q, true))
        }
    }
    val selected = all.firstOrNull { it.id == selectedId }

    // Линии маршрутов и остановки (из приложения, обновляются с новой сборкой).
    LaunchedEffect(Unit) { Routes.load(ctx) }
    val routesReady by Routes.ready.collectAsState()
    val heading = remember(selected, routesReady) { if (routesReady) selected?.let { Routes.headingOf(it) } else null }
    val routeItems = remember(heading, focus, routesReady, all) {
        when {
            heading != null -> listOf(RouteOverlay.Item(heading.line, heading.route.kind.color, primary = true, passedPos = heading.pos))
            focus != null && routesReady -> {
                val r = all.firstOrNull { it.routeKey == focus }?.routeId?.let { Routes.route(it) } ?: Routes.find(focus!!)
                r?.dirs?.map { RouteOverlay.Item(it, r.kind.color, primary = false) } ?: emptyList()
            }
            else -> emptyList()
        }
    }

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()

    fun showRoute(key: String) {
        focus = key
        selectedId = null
        query = ""
        focusManager.clearFocus()
        val mv = mapRef ?: return
        val pts = all.filter { it.routeKey == key }.map { GeoPoint(it.lat, it.lon) }
        when {
            pts.isEmpty() -> toast("Сейчас машин на этом маршруте нет")
            pts.size == 1 -> mv.controller.animateTo(pts[0], 15.0, 500L)
            else -> mv.post {
                try {
                    mv.zoomToBoundingBox(BoundingBox.fromGeoPoints(pts).increaseByScale(1.15f), true, (56 * density).toInt())
                } catch (_: Exception) {
                    mv.controller.animateTo(pts[0], 14.0, 500L)
                }
            }
        }
    }

    fun startLocate() {
        val mv = mapRef ?: return
        val ov = myLoc ?: MyLocationNewOverlay(GpsMyLocationProvider(ctx), mv).also {
            mv.overlays.add(it)
            myLoc = it
        }
        ov.enableMyLocation()
        locOn = true
        val here = ov.myLocation
        if (here != null) {
            mv.controller.animateTo(here, 16.0, 600L)
        } else {
            ov.runOnFirstFix { mv.post { ov.myLocation?.let { mv.controller.animateTo(it, 16.0, 600L) } } }
            scope.launch {
                delay(12_000)
                if (ov.myLocation == null) toast("Не удалось определить место — возможно, GPS глушат")
            }
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.any { it }) startLocate() else toast("Без доступа к геопозиции карта просто не покажет, где вы")
    }

    fun locate() {
        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (granted) startLocate() else permLauncher.launch(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        )
    }

    fun toggleFav(key: String) {
        val f = if (key in favorites) favorites - key else favorites + key
        favorites = f
        prefs.favorites = f
    }

    Box(Modifier.fillMaxSize().background(C.bg)) {
        MapHost(
            prefs = prefs,
            light = C.light,
            layer = layer,
            vehicles = visible,
            routeItems = routeItems,
            selectedId = selectedId,
            onTap = { v -> selectedId = v?.id; focusManager.clearFocus() },
            onReady = { mapRef = it },
            onPause = { myLoc?.disableMyLocation() },
            onResume = { if (locOn) myLoc?.enableMyLocation() },
        )

        // ── Верх: поиск, виды транспорта, избранное ──
        Column(
            Modifier.fillMaxWidth().statusBarsPadding().padding(top = 8.dp),
        ) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                SearchField(
                    value = query,
                    onChange = { query = it; selectedId = null },
                    onDone = {
                        focusManager.clearFocus()
                        val q = query.trim()
                        val keys = all.filter { it.route.equals(q, true) }.map { it.routeKey }.distinct()
                        if (keys.size == 1) showRoute(keys[0])
                    },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                RoundButton(Icons.Filled.Info, "Информация") { showInfo = true }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                focus?.let { key ->
                    val r = RouteRef.parse(key)
                    if (r != null) {
                        Chip(
                            text = "${r.kind.title} ${r.route}",
                            dot = Color(r.kind.color),
                            active = true,
                            trailing = "✕",
                        ) { focus = null; selectedId = null }
                    }
                }
                for (k in listOf(Kind.TRAM, Kind.TROLLEY, Kind.BUS, Kind.OTHER)) {
                    val count = all.count { it.kind == k }
                    if (k == Kind.OTHER && count == 0) continue
                    val on = k.code.toString() !in hidden
                    Chip(
                        text = if (count > 0) "${k.plural} $count" else k.plural,
                        dot = Color(k.color),
                        active = on,
                        dim = !on,
                    ) {
                        val code = k.code.toString()
                        val h = if (on) hidden + code else hidden - code
                        hidden = h
                        prefs.hiddenKinds = h
                    }
                }
                for (key in favorites.sortedWith(routeKeyOrder)) {
                    if (key == focus) continue
                    val r = RouteRef.parse(key) ?: continue
                    val count = all.count { it.routeKey == key }
                    Chip(text = "★ ${r.route}" + if (count > 0) " · $count" else "", dot = Color(r.kind.color), active = false) {
                        showRoute(key)
                    }
                }
            }
        }

        // ── Справа внизу: маршруты и «где я» ──
        Column(
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding()
                .padding(end = 12.dp, bottom = if (selected != null) 200.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box {
                RoundButton(LayersIcon, "Карта") { showLayers = true }
                DropdownMenu(
                    expanded = showLayers,
                    onDismissRequest = { showLayers = false },
                    containerColor = C.bar,
                ) {
                    for (l in MapLayer.entries) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    (if (l == layer) "✓  " else "    ") + l.title,
                                    fontWeight = if (l == layer) FontWeight.Bold else FontWeight.Normal,
                                    color = if (l == layer) C.accent else C.text,
                                )
                            },
                            onClick = { layer = l; prefs.layer = l.ordinal; showLayers = false },
                        )
                    }
                }
            }
            RoundButton(Icons.Filled.List, "Маршруты") { showRoutes = true }
            RoundButton(Icons.Filled.LocationOn, "Где я", tint = if (locOn) C.accent else C.text) { locate() }
        }

        // ── Низ: состояние данных и карточка машины ──
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp),
        ) {
            StatusPill(live.error, live.updatedAt, live.loading, visible.size, all.size, now) { showInfo = true }
            AnimatedVisibility(
                visible = selected != null,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
            ) {
                // Пока карточка уезжает, selected уже null — держим последнюю машину.
                var last by remember { mutableStateOf<Vehicle?>(null) }
                if (selected != null) last = selected
                last?.let { v -> Column {
                    Spacer(Modifier.height(10.dp))
                    VehicleCard(
                        v = v,
                        heading = heading?.takeIf { selected?.id == v.id },
                        nowSec = nowSec,
                        fav = v.routeKey in favorites,
                        focused = focus == v.routeKey,
                        onFav = { toggleFav(v.routeKey) },
                        onFocus = { if (focus == v.routeKey) focus = null else showRoute(v.routeKey) },
                        onClose = { selectedId = null },
                    )
                } }
            }
        }
    }

    if (showRoutes) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = false)
        ModalBottomSheet(
            onDismissRequest = { showRoutes = false },
            sheetState = sheet,
            containerColor = C.bar,
        ) {
            RoutesSheet(all, favorites) { key ->
                showRoutes = false
                showRoute(key)
            }
        }
    }

    if (showInfo) {
        InfoDialog(
            debug = live.debug,
            nowSec = nowSec,
            theme = theme,
            onTheme = onTheme,
            onRefresh = { scope.launch { Live.refresh() } },
            onCopy = { text -> copy(ctx, text); toast("Скопировано") },
            onClose = { showInfo = false },
        )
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

fun ago(sec: Long): String = when {
    sec < 60 -> "$sec с"
    sec < 3600 -> "${sec / 60} мин"
    else -> "${sec / 3600} ч"
}

private fun copy(ctx: Context, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("debug", text))
}

// ─────────────────────────── Элементы ───────────────────────────

/** Плоская панель как в приложении для самоката: фон карточки и тонкая рамка, чтобы не терялась на карте. */
@Composable
private fun Modifier.panel(shape: androidx.compose.ui.graphics.Shape): Modifier =
    this.shadow(if (C.light) 3.dp else 0.dp, shape).clip(shape).background(C.card).border(1.dp, C.line, shape)

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, onDone: () -> Unit, modifier: Modifier) {
    Row(
        modifier
            .height(50.dp)
            .panel(RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, null, tint = C.muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text("Номер маршрута", color = C.faint, fontSize = 15.sp)
            BasicTextField(
                value = value,
                onValueChange = { onChange(it.take(8)) },
                singleLine = true,
                textStyle = TextStyle(fontFamily = Manrope, fontSize = 15.sp, color = C.text, fontWeight = FontWeight.SemiBold),
                cursorBrush = SolidColor(C.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onDone() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            Icon(
                Icons.Filled.Close, "Очистить", tint = C.muted,
                modifier = Modifier.size(20.dp).clip(CircleShape).clickable { onChange("") },
            )
        }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, desc: String, tint: Color = C.text, onClick: () -> Unit) {
    Box(
        Modifier
            .size(50.dp)
            .panel(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun Chip(
    text: String,
    dot: Color?,
    active: Boolean,
    dim: Boolean = false,
    trailing: String? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .height(34.dp)
            .shadow(if (C.light) 3.dp else 0.dp, shape)
            .clip(shape)
            .background(if (active && trailing != null) C.accentBg else C.card)
            .border(1.dp, if (active && trailing != null) C.accent else C.line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (dim) dot.copy(alpha = 0.3f) else dot))
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (dim) C.faint else C.text,
            maxLines = 1,
        )
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            Text(trailing, fontSize = 12.sp, color = C.accent, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun StatusPill(
    error: String?,
    updatedAt: Long,
    loading: Boolean,
    shown: Int,
    total: Int,
    now: Long,
    onClick: () -> Unit,
) {
    val age = if (updatedAt > 0) (now - updatedAt) / 1000 else -1
    val (color, text) = when {
        updatedAt == 0L && error == null -> C.muted to "Загружаем транспорт…"
        updatedAt == 0L -> C.red to "Нет данных · $error"
        error != null -> C.amber to "Связь пропала · данные ${ago(age)} назад"
        age > 45 -> C.amber to "Данные ${ago(age)} назад"
        else -> C.green to (if (shown == total) "$total на линии" else "$shown из $total на карте") + " · ${ago(age)} назад"
    }
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .heightIn(min = 32.dp)
            .panel(shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (loading && updatedAt == 0L) C.muted else color))
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 12.5.sp, color = C.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun RouteBadge(kind: Kind, route: String, big: Boolean = false) {
    val shape = RoundedCornerShape(if (big) 14.dp else 10.dp)
    Box(
        Modifier
            .heightIn(min = if (big) 48.dp else 30.dp)
            .clip(shape)
            .background(Color(kind.color))
            .padding(horizontal = if (big) 14.dp else 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            route,
            fontFamily = Chakra,
            fontWeight = FontWeight.Bold,
            fontSize = if (big) 24.sp else 15.sp,
            color = Color(0xFF0A0E11),
            maxLines = 1,
        )
    }
}

@Composable
private fun VehicleCard(
    v: Vehicle,
    heading: Heading?,
    nowSec: Long,
    fav: Boolean,
    focused: Boolean,
    onFav: () -> Unit,
    onFocus: () -> Unit,
    onClose: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .panel(RoundedCornerShape(18.dp))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RouteBadge(v.kind, v.route, big = true)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    v.kind.title.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    color = Color(v.kind.color), letterSpacing = 0.8.sp,
                )
                Text(
                    heading?.line?.head?.takeIf { it.isNotBlank() }?.let { "→ $it" }
                        ?: heading?.route?.name?.takeIf { it.isNotBlank() }
                        ?: "Направление неизвестно",
                    fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                heading?.next?.let {
                    Text("Далее: ${it.name}", fontSize = 13.sp, color = C.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Icon(
                Icons.Filled.Star, if (fav) "Убрать из избранного" else "В избранное",
                tint = if (fav) C.amber else C.faint,
                modifier = Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onFav).padding(8.dp),
            )
            Icon(
                Icons.Filled.Close, "Закрыть", tint = C.muted,
                modifier = Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClose).padding(9.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val speed = v.speedKmh
            val age = v.ageSec(nowSec)
            StatTile(
                "СКОРОСТЬ", speed?.let { "${it.toInt()}" } ?: "—",
                if (speed != null) "км/ч, средняя" else "ждём 2-ю отметку",
                Modifier.weight(1f),
            )
            StatTile("БОРТ", v.board ?: "—", "номер", Modifier.weight(1f))
            val (av, au) = agoParts(age)
            StatTile("ОТМЕТКА", av, au, Modifier.weight(1f), warn = (age ?: 0) > 300)
        }
        Spacer(Modifier.height(12.dp))
        val shape2 = RoundedCornerShape(14.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(shape2)
                .background(if (focused) C.accentBg else C.accent)
                .then(if (focused) Modifier.border(1.dp, C.accent, shape2) else Modifier)
                .clickable(onClick = onFocus),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (focused) "Показать весь транспорт" else "Весь маршрут ${v.route}",
                fontWeight = FontWeight.Bold, fontSize = 15.sp,
                color = if (focused) C.accent else C.onAccent,
            )
        }
    }
}

private fun agoParts(sec: Long?): Pair<String, String> = when {
    sec == null -> "—" to "нет времени"
    sec < 60 -> "$sec" to "с назад"
    sec < 3600 -> "${sec / 60}" to "мин назад"
    else -> "${sec / 3600}" to "ч назад"
}

/** Плитка как в приложении для самоката: подпись, крупное число, единица. */
@Composable
private fun StatTile(label: String, value: String, unit: String, modifier: Modifier, warn: Boolean = false) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (warn) C.amberBg else C.bg)
            .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Text(label, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = C.muted, letterSpacing = 0.6.sp)
        Spacer(Modifier.height(3.dp))
        Text(
            value, fontFamily = Chakra, fontWeight = FontWeight.SemiBold, fontSize = 24.sp,
            color = if (warn) C.amber else C.text, maxLines = 1,
        )
        Text(unit, fontSize = 11.sp, color = C.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoutesSheet(all: List<Vehicle>, favorites: Set<String>, onPick: (String) -> Unit) {
    val byKind = remember(all) {
        all.groupBy { it.kind }.mapValues { (_, list) ->
            list.groupingBy { it.route }.eachCount().toSortedMap(routeOrder)
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
    ) {
        Text("Маршруты на линии", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Число — сколько машин сейчас едет", fontSize = 13.sp, color = C.muted)
        if (all.isEmpty()) {
            Spacer(Modifier.height(20.dp))
            Text("Данных пока нет", color = C.muted)
        }
        for (k in listOf(Kind.TRAM, Kind.TROLLEY, Kind.BUS, Kind.OTHER)) {
            val routes = byKind[k] ?: continue
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Color(k.color)))
                Spacer(Modifier.width(8.dp))
                Text(k.plural.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = C.muted, letterSpacing = 0.8.sp)
                Spacer(Modifier.width(8.dp))
                Text("${routes.size} маршр. · ${routes.values.sum()} машин", fontSize = 12.sp, color = C.muted)
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((route, count) in routes) {
                    val key = "${k.code}:$route"
                    val shape = RoundedCornerShape(12.dp)
                    Row(
                        Modifier
                            .clip(shape)
                            .background(C.line)
                            .then(if (key in favorites) Modifier.border(1.dp, C.amber, shape) else Modifier)
                            .clickable { onPick(key) }
                            .padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RouteBadge(k, route)
                        Spacer(Modifier.width(8.dp))
                        Text("$count", fontFamily = Chakra, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = C.soft)
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoDialog(
    debug: Debug?,
    nowSec: Long,
    theme: Int,
    onTheme: (Int) -> Unit,
    onRefresh: () -> Unit,
    onCopy: (String) -> Unit,
    onClose: () -> Unit,
) {
    val lines = buildList {
        add("Версия" to BuildConfig.VERSION_NAME)
        add("Источник" to Feed.SOURCE)
        add("Маршруты" to (Routes.version.takeIf { it.isNotBlank() }?.let { "данные от ${it.take(4)}-${it.drop(4).take(2)}-${it.drop(6)}" } ?: "загружаются"))
        add("Обновление" to "каждые ${MainActivity.REFRESH_MS / 1000} с, пока приложение открыто")
        if (debug == null) {
            add("Статус" to "ещё не запрашивали")
        } else {
            add("Статус" to if (debug.ok) "получено" else "ошибка")
            add("Запрос" to "${ago((nowSec - debug.at / 1000).coerceAtLeast(0))} назад, ${debug.ms} мс")
            add("HTTP" to if (debug.httpCode > 0) debug.httpCode.toString() else "—")
            if (debug.ok) {
                add("Формат" to debug.format)
                add("Размер" to "${debug.bytes / 1024} КБ")
                add("Машин" to debug.count.toString())
                add("По видам" to Kind.entries.filter { (debug.kinds[it] ?: 0) > 0 }.joinToString(", ") { "${it.plural.lowercase()} ${debug.kinds[it]}" })
                add("С временем" to "${debug.withTs} из ${debug.count}")
                add("Со скоростью" to "${debug.withSpeed} из ${debug.count}")
                add("С направлением" to "${debug.withBearing} из ${debug.count}")
                debug.feedTs?.let { add("Время фида" to "${ago((nowSec - it).coerceAtLeast(0))} назад") }
            }
            debug.message?.let { add("Ошибка" to it) }
        }
    }
    val text = buildString {
        lines.forEach { (k, v) -> append(k).append(": ").append(v).append('\n') }
        append("URL: ").append(debug?.url ?: Feed.REALTIME_URL).append('\n')
        if (!debug?.preview.isNullOrEmpty()) append("Начало ответа:\n").append(debug!!.preview)
    }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = C.bar,
        title = { Text("Транспорт Києва", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Тема", fontSize = 12.sp, color = C.muted)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Как в системе", "Тёмная", "Светлая").forEachIndexed { i, s ->
                        Chip(text = s, dot = null, active = theme == i, trailing = if (theme == i) "✓" else null) { onTheme(i) }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text("Данные", fontSize = 12.sp, color = C.muted)
                Spacer(Modifier.height(6.dp))
                for ((k, v) in lines) {
                    Row(Modifier.padding(vertical = 3.dp)) {
                        Text(k, fontSize = 13.sp, color = C.muted, modifier = Modifier.width(118.dp))
                        Text(v, fontSize = 13.sp, color = C.text)
                    }
                }
                if (!debug?.preview.isNullOrEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("Начало ответа сервера", fontSize = 12.sp, color = C.muted)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        debug!!.preview,
                        fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, color = C.soft,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.line).padding(8.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "Данные: портал открытых данных Киева (data.kyivcity.gov.ua), КП «Київпастранс». Линии маршрутов и остановки — © участники OpenStreetMap (ODbL), где их нет — по данным города. Карта © OpenStreetMap или © Google.",
                    fontSize = 11.sp, color = C.faint,
                )
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { onCopy(text) }) { Text("Копировать", color = C.muted) }
                TextButton(onClick = onRefresh) { Text("Обновить", color = C.accent) }
                TextButton(onClick = onClose) { Text("Закрыть", color = C.accent, fontWeight = FontWeight.Bold) }
            }
        },
    )
}
