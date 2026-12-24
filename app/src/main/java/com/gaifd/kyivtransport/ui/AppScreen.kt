package com.gaifd.kyivtransport.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import com.gaifd.kyivtransport.data.Arrivals
import com.gaifd.kyivtransport.data.Kind
import com.gaifd.kyivtransport.data.Live
import com.gaifd.kyivtransport.data.Metro
import com.gaifd.kyivtransport.data.Prefs
import com.gaifd.kyivtransport.data.Routes
import com.gaifd.kyivtransport.data.Stop
import com.gaifd.kyivtransport.data.Track
import com.gaifd.kyivtransport.data.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

/** Что открыто на нижней панели. */
sealed interface Panel {
    data object Home : Panel
    data object Metro : Panel
    data class OfStop(val stop: Stop) : Panel
    data class OfRoute(val key: String, val dir: Int) : Panel
    data class OfVehicle(val id: String) : Panel
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScreen(prefs: Prefs, theme: Int, clock: () -> Long = System::currentTimeMillis, onTheme: (Int) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val live by Live.state.collectAsState()
    val net by Routes.network.collectAsState()
    val update by Updater.state.collectAsState()
    var skipped by remember { mutableIntStateOf(prefs.skippedVersion) }
    LifecycleStartEffect(Unit) {
        Updater.check(ctx.applicationContext, manual = false)
        onStopOrDispose { }
    }
    LaunchedEffect(Unit) { Routes.load(ctx); Routes.update(ctx.applicationContext, prefs) }

    var favRoutes by remember { mutableStateOf(prefs.favorites) }
    var favStops by remember { mutableStateOf(prefs.favoriteStops) }
    var hidden by remember { mutableStateOf(prefs.hiddenKinds) }
    var onlyMine by remember { mutableStateOf(prefs.onlyMine) }
    var layer by remember { mutableStateOf(MapLayer.of(prefs.layer)) }
    var stack by remember { mutableStateOf<List<Panel>>(listOf(Panel.Home)) }
    var tab by remember { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var here by remember { mutableStateOf(prefs.lat to prefs.lon) }
    var map by remember { mutableStateOf<MapView?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var myLoc by remember { mutableStateOf<MyLocationNewOverlay?>(null) }
    var locOn by remember { mutableStateOf(false) }
    val panel = stack.last()

    // Часы для «N с назад» и прогноза.
    var now by remember { mutableLongStateOf(clock()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = clock() } }
    val nowSec = now / 1000

    val tracks by produceState(emptyList<Track>(), live.vehicles, net) {
        val n = net ?: return@produceState
        val list = live.vehicles
        value = withContext(Dispatchers.Default) { list.mapNotNull { n.locate(it) } }
    }
    // Поезда метро считаем по часам: каждую секунду, когда на них смотрят, иначе — изредка, для прибытий на станции.
    val watching = when (panel) {
        Panel.Home -> onlyMine && favRoutes.any { it.startsWith("${Kind.METRO.code}:") }
        Panel.Metro -> true
        is Panel.OfStop -> panel.stop.metro
        is Panel.OfRoute -> panel.key.startsWith("${Kind.METRO.code}:")
        is Panel.OfVehicle -> Metro.isTrain(panel.id)
    }
    val trains = remember(net, if (watching) nowSec else nowSec / 10) { net?.metro?.at(nowSec) }
    val arrivals = remember(tracks, trains) { Arrivals(tracks + trains?.running.orEmpty(), trains?.waiting.orEmpty()) }
    val everyone = remember(live.vehicles, trains) { live.vehicles + trains?.running.orEmpty().map { it.vehicle } }
    var metroLines by remember { mutableStateOf(prefs.metroLines) }
    val colors = remember(favRoutes) { mineColors(favRoutes) }

    val scaffold = rememberBottomSheetScaffoldState()
    val sheet = scaffold.bottomSheetState
    val navBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val peek = navBar + when (panel) {
        Panel.Home -> 270.dp
        Panel.Metro -> 300.dp
        is Panel.OfStop -> 330.dp
        is Panel.OfRoute -> 300.dp
        is Panel.OfVehicle -> 300.dp
    }
    SideEffect {
        camera?.top = with(density) { (statusBar + 72.dp).roundToPx() }
        camera?.bottom = with(density) { peek.roundToPx() }
    }

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()

    fun open(p: Panel) {
        searching = false
        // Повторное открытие того же не копит историю; переключение направления заменяет маршрут.
        val top = stack.last()
        stack = when {
            p == top -> stack
            top is Panel.OfRoute && p is Panel.OfRoute && top.key == p.key -> stack.dropLast(1) + p
            else -> (stack + p).takeLast(12).let { if (it.first() == Panel.Home) it else listOf<Panel>(Panel.Home) + it }
        }
        scope.launch { sheet.partialExpand() }
    }
    fun back() { if (stack.size > 1) stack = stack.dropLast(1) }
    fun home() { stack = listOf(Panel.Home) }

    BackHandler(enabled = searching || stack.size > 1 || sheet.currentValue == SheetValue.Expanded) {
        when {
            searching -> searching = false
            stack.size > 1 -> back()
            else -> scope.launch { sheet.partialExpand() }
        }
    }

    // Карта едет к тому, что открыли.
    LaunchedEffect(panel, camera, net) {
        val cam = camera ?: return@LaunchedEffect
        val mv = map ?: return@LaunchedEffect
        val pad = with(density) { 36.dp.roundToPx() }
        when (panel) {
            Panel.Home -> {}
            Panel.Metro -> cam.fit(
                net?.metro?.lines.orEmpty().filter { it.route.number in metroLines }.flatMap { l -> l.route.dirs[0].stops.map { it.lat to it.lon } }, pad + pad / 2,
            )
            is Panel.OfStop -> cam.go(panel.stop.lat, panel.stop.lon, mv.zoomLevelDouble.coerceIn(15.5, 17.5))
            is Panel.OfVehicle -> everyone.firstOrNull { it.id == panel.id }?.let {
                cam.go(it.lat, it.lon, mv.zoomLevelDouble.coerceIn(14.5, 17.5))
            }
            is Panel.OfRoute -> {
                val line = net?.find(panel.key)?.dirs?.let { d -> d.firstOrNull { it.dir == panel.dir } ?: d.first() }
                val pts = line?.let { l -> l.lat.indices.map { l.lat[it] to l.lon[it] } }
                    ?: live.vehicles.filter { it.routeKey.equals(panel.key, true) }.map { it.lat to it.lon }
                cam.fit(pts, pad)
            }
        }
    }

    // ── Где я ──
    fun locate(move: Boolean) {
        val mv = map ?: return
        val cam = camera ?: return
        val ov = myLoc ?: MyLocationNewOverlay(GpsMyLocationProvider(ctx), mv).also {
            val dot = locationDot(ctx)
            it.setPersonIcon(dot)
            it.setDirectionIcon(dot)
            it.setPersonAnchor(0.5f, 0.5f)
            it.setDirectionAnchor(0.5f, 0.5f)
            mv.overlays.add(0, it)
            myLoc = it
        }
        ov.enableMyLocation()
        locOn = true
        fun show(p: GeoPoint) {
            // В Киеве GPS глушат и подменяют: место в другом городе не показываем.
            if (p.latitude in 50.15..50.80 && p.longitude in 29.95..31.15) cam.go(p.latitude, p.longitude, 16.3)
            else toast("GPS показывает место далеко от Киева — похоже, сигнал глушат")
        }
        if (!move) return
        val p = ov.myLocation
        if (p != null) show(p) else {
            ov.runOnFirstFix { mv.post { ov.myLocation?.let { show(it) } } }
            scope.launch {
                delay(12_000)
                if (ov.myLocation == null) toast("Не удалось определить место — возможно, GPS глушат")
            }
        }
    }
    fun allowed(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    fun canLocate() = allowed(Manifest.permission.ACCESS_FINE_LOCATION) || allowed(Manifest.permission.ACCESS_COARSE_LOCATION)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.any { it }) locate(true) else toast("Без доступа к геопозиции карта не покажет, где вы")
    }

    val age = if (live.updatedAt > 0) (now - live.updatedAt) / 1000 else -1
    val trouble = when {
        live.updatedAt > 0 -> null
        live.error != null -> "Нет данных о машинах: ${live.error}. Остановки и маршруты работают."
        else -> "Загружаем, где сейчас машины…"
    }

    val env = Env(
        net = net, vehicles = everyone, arrivals = arrivals, nowSec = nowSec,
        favRoutes = favRoutes, favStops = favStops, trouble = trouble,
        openStop = { open(Panel.OfStop(it)) },
        openRoute = { k, d -> open(Panel.OfRoute(k, d)) },
        openVehicle = { open(Panel.OfVehicle(it)) },
        toggleRoute = { k -> favRoutes = if (k in favRoutes) favRoutes - k else favRoutes + k; prefs.favorites = favRoutes },
        toggleStop = { s -> favStops = if (s.key in favStops) favStops - s.key else favStops + s.key; prefs.favoriteStops = favStops },
        setRoutes = { favRoutes = it; prefs.favorites = it; if (it.isEmpty()) { onlyMine = false; prefs.onlyMine = false } },
        picked = { onlyMine = favRoutes.isNotEmpty(); prefs.onlyMine = onlyMine; scope.launch { sheet.partialExpand() } },
        close = { home() },
        bottomPadding = PaddingValues(bottom = navBar + 24.dp),
    )

    val content = remember(panel, everyone, arrivals, net, hidden, onlyMine, favRoutes, metroLines) {
        val all = everyone
        val stops = net?.served.orEmpty()
        when (panel) {
            Panel.Home -> MapContent(
                // Свои маршруты показываем все, даже если их вид транспорта скрыт. Избранных нет — фильтр не действует.
                if (onlyMine && favRoutes.isNotEmpty()) all.filter { it.routeKey in favRoutes }
                // Поезда метро — расчётные, среди настоящих машин их не показываем: для них есть режим «Метро».
                else all.filter { it.kind != Kind.METRO && it.kind.code.toString() !in hidden },
                stops, colors = if (onlyMine) colors else emptyMap(),
            )
            Panel.Metro -> {
                val shown = net?.metro?.lines.orEmpty().filter { it.route.number in metroLines }
                MapContent(
                    all.filter { it.kind == Kind.METRO && it.route in metroLines }, stops,
                    shown.map { RouteOverlay.Item(it.route.dirs[0], Kind.METRO.colorOf(it.route.number), twoWay = true) },
                    routeStops = shown.flatMap { it.route.dirs[0].stops }.toSet(),
                )
            }
            is Panel.OfStop -> {
                val coming = arrivals.at(panel.stop, clock() / 1000).map { it.track.vehicle }.filter { arrivals.track(it.id) != null }.distinctBy { it.id }
                MapContent(coming, stops, selectedStop = panel.stop)
            }
            is Panel.OfRoute -> {
                val r = net?.find(panel.key)
                val line = r?.dirs?.let { d -> d.firstOrNull { it.dir == panel.dir } ?: d.first() }
                val mine = all.filter { v ->
                    v.routeKey.equals(panel.key, true) && (line == null || arrivals.track(v.id).let { it == null || it.line === line })
                }
                MapContent(
                    mine, stops, line?.let { listOf(RouteOverlay.Item(it, r.kind.colorOf(r.number))) }.orEmpty(),
                    routeStops = line?.stops?.toSet(),
                )
            }
            is Panel.OfVehicle -> {
                val t = arrivals.track(panel.id)
                val me = all.firstOrNull { it.id == panel.id }
                val mine = if (t != null) arrivals.onLine(t.line).map { it.vehicle } else listOfNotNull(me)
                MapContent(
                    mine, stops, t?.let { listOf(RouteOverlay.Item(it.line, it.route.kind.colorOf(it.route.number), it.meters)) }.orEmpty(),
                    selectedVehicle = panel.id, routeStops = t?.line?.stops?.toSet(),
                )
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        BottomSheetScaffold(
            scaffoldState = scaffold,
            sheetPeekHeight = peek,
            sheetContainerColor = C.surface,
            sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            sheetShadowElevation = 16.dp,
            sheetDragHandle = {
                Box(Modifier.padding(top = 10.dp, bottom = 12.dp).size(36.dp, 4.dp).clip(CircleShape).background(C.line))
            },
            sheetContent = {
                Box(Modifier.fillMaxWidth().fillMaxHeight(0.86f)) {
                    // Своя прокрутка у каждой панели.
                    key(panel.let { if (it is Panel.OfRoute) it.key else it }) {
                        when (panel) {
                            Panel.Home -> HomePanel(env, tab, { tab = it; if (it == 2) scope.launch { sheet.expand() } }, here)
                            Panel.Metro -> MetroPanel(env, metroLines) { n ->
                                metroLines = if (n in metroLines) metroLines - n else metroLines + n
                                prefs.metroLines = metroLines
                            }
                            is Panel.OfStop -> StopPanel(env, panel.stop)
                            is Panel.OfRoute -> RoutePanel(env, panel.key, panel.dir) { open(Panel.OfRoute(panel.key, it)) }
                            is Panel.OfVehicle -> {
                                val v = everyone.firstOrNull { it.id == panel.id }
                                if (v != null) VehiclePanel(env, v) else if (Metro.isTrain(panel.id)) Note("Поезд дошёл до конечной.")
                                else Note("Машина пропала из данных города — ушла с линии или потеряла связь.")
                            }
                        }
                    }
                }
            },
        ) {
            Box(Modifier.fillMaxSize()) {
                MapHost(
                    prefs = prefs, light = C.light, layer = layer, content = content,
                    onVehicle = { open(Panel.OfVehicle(it.id)) },
                    onStop = { s -> if (s != null) open(Panel.OfStop(s)) else home() },
                    onMoved = { camera?.center?.let { here = it.latitude to it.longitude } },
                    onReady = { m, c ->
                        map = m
                        c.top = with(density) { (statusBar + 72.dp).roundToPx() }
                        c.bottom = with(density) { peek.roundToPx() }
                        camera = c
                        c.go(prefs.lat, prefs.lon, prefs.zoom, animate = false)
                    },
                    onPause = { myLoc?.disableMyLocation() },
                    onResume = { if (locOn) myLoc?.enableMyLocation() },
                )
                LaunchedEffect(map) { if (map != null && canLocate()) locate(false) }

                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 8.dp)) {
                    SearchBar({ searching = true }, { settings = true })
                    if (live.error != null || age > 45) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (live.updatedAt == 0L) "Машины не загрузились: ${live.error}" else "Связь пропала, данные ${ago(age)} назад",
                            Modifier.padding(horizontal = 12.dp).shadow(4.dp, RoundedCornerShape(12.dp)).background(C.warnBg)
                                .clickable { scope.launch { Live.refresh() } }.padding(horizontal = 14.dp, vertical = 10.dp),
                            fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = C.warn, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (panel == Panel.Home && update.release().let { it != null && it.code != skipped }) {
                        Spacer(Modifier.height(8.dp))
                        UpdateCard(update) { update.release()?.let { skipped = it.code; prefs.skippedVersion = it.code } }
                    }
                    if (panel == Panel.Home) KindFilter(live.vehicles.groupingBy { it.kind }.eachCount(), hidden,
                        mine = onlyMine && favRoutes.isNotEmpty(), onMetro = { open(Panel.Metro) },
                        onMine = {
                            if (favRoutes.isEmpty()) { tab = 2; toast("Отметьте свои маршруты галочками"); scope.launch { sheet.expand() } }
                            else { onlyMine = !onlyMine; prefs.onlyMine = onlyMine }
                        },
                    ) { code ->
                        // Нажали на вид транспорта в режиме «Мои» — возвращаемся к обычной карте.
                        if (onlyMine) { onlyMine = false; prefs.onlyMine = false; if (code !in hidden) return@KindFilter }
                        hidden = if (code in hidden) hidden - code else hidden + code
                        prefs.hiddenKinds = hidden
                    }
                    if (panel == Panel.Home && onlyMine && favRoutes.isNotEmpty()) MineStrip(
                        favRoutes, colors, everyone, (LocalConfiguration.current.screenHeightDp.dp - peek - 230.dp).coerceAtLeast(110.dp),
                        Modifier.align(Alignment.End),
                    ) { open(Panel.OfRoute(it, 0)) }
                }

                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 8.dp, end = 12.dp, bottom = peek + 12.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        if (layer == MapLayer.OSM) "© OpenStreetMap" else "© Google", Modifier.weight(1f),
                        fontSize = 10.5.sp, color = if (layer.recolor) C.muted else Color.White,
                    )
                    CircleButton(Ic.MyLocation, "Где я", tint = if (locOn) Color(0xFF2468E5) else C.text) {
                        if (canLocate()) locate(true) else ask.launch(
                            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                        )
                    }
                }
            }
        }

        if (searching) SearchScreen(env, here) { searching = false }
    }

    if (settings) ModalBottomSheet(
        onDismissRequest = { settings = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = C.surface,
    ) {
        SettingsContent(
            update, theme, onTheme, layer, { layer = it; prefs.layer = it.ordinal }, net, live.debug, nowSec,
            onRefresh = { scope.launch { Live.refresh() } },
            onCopy = {
                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("debug", it))
                toast("Скопировано")
            },
        )
    }
}

@Composable
private fun SearchBar(onSearch: () -> Unit, onSettings: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 12.dp).fillMaxWidth().shadow(8.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp))
            .background(C.surface).clickable(onClick = onSearch).heightIn(min = 54.dp).padding(start = 18.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, null, tint = C.text, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text("Остановка или маршрут", Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.muted)
        PlainButton(Icons.Filled.Settings, "Настройки", onClick = onSettings)
    }
}

/** Какие виды транспорта показывать на карте. */
@Composable
private fun KindFilter(counts: Map<Kind, Int>, hidden: Set<String>, mine: Boolean, onMetro: () -> Unit, onMine: () -> Unit, onToggle: (String) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.shadow(4.dp, CircleShape).clip(CircleShape).background(if (mine) C.sun else C.surface)
                .clickable(onClick = onMine).heightIn(min = 40.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val ink = if (mine) Color(0xFF141A24) else C.muted
            Icon(Icons.Filled.Star, null, tint = ink, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Мои", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = ink)
        }
        Row(
            Modifier.shadow(4.dp, CircleShape).clip(CircleShape).background(C.surface)
                .clickable(onClick = onMetro).heightIn(min = 40.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Ic.Metro, "Метро", tint = C.text, modifier = Modifier.size(20.dp))
        }
        for (k in listOf(Kind.TRAM, Kind.TROLLEY, Kind.BUS)) {
            val code = k.code.toString()
            val on = !mine && code !in hidden
            Row(
                Modifier.shadow(4.dp, CircleShape).clip(CircleShape).background(if (on) Color(k.color) else C.surface)
                    .clickable { onToggle(code) }.heightIn(min = 40.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val ink = if (on) Color.White else C.muted
                Icon(Ic.of(k), k.plural, tint = ink, modifier = Modifier.size(18.dp))
                counts[k]?.let {
                    Spacer(Modifier.width(6.dp))
                    Text("$it", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = ink)
                }
            }
        }
    }
}

/** Синяя точка «вы здесь». */
private fun locationDot(ctx: Context): Bitmap {
    val d = ctx.resources.displayMetrics.density
    val size = (24 * d).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = 0x332468E5
    c.drawCircle(size / 2f, size / 2f, 12 * d, p)
    p.color = 0xFFFFFFFF.toInt()
    c.drawCircle(size / 2f, size / 2f, 8.5f * d, p)
    p.color = 0xFF2468E5.toInt()
    c.drawCircle(size / 2f, size / 2f, 6 * d, p)
    return bmp
}
