package com.gaifd.kyivtransport.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gaifd.kyivtransport.data.Arrival
import com.gaifd.kyivtransport.data.Arrivals
import com.gaifd.kyivtransport.data.Kind
import com.gaifd.kyivtransport.data.Model
import com.gaifd.kyivtransport.data.Network
import com.gaifd.kyivtransport.data.RouteInfo
import com.gaifd.kyivtransport.data.RouteLine
import com.gaifd.kyivtransport.data.RouteRef
import com.gaifd.kyivtransport.data.Stop
import com.gaifd.kyivtransport.data.Track
import com.gaifd.kyivtransport.data.Vehicle
import com.gaifd.kyivtransport.data.routeKeyOrder
import com.gaifd.kyivtransport.data.routeOrder

/** Общее для всех панелей: данные и переходы. */
class Env(
    val net: Network?,
    val vehicles: List<Vehicle>,
    val arrivals: Arrivals,
    val nowSec: Long,
    val favRoutes: Set<String>,
    val favStops: Set<String>,
    /** Данных о машинах нет совсем: почему. null — всё в порядке. */
    val trouble: String?,
    val openStop: (Stop) -> Unit,
    val openRoute: (String, Int) -> Unit,
    val openVehicle: (String) -> Unit,
    val toggleRoute: (String) -> Unit,
    val toggleStop: (Stop) -> Unit,
    val setRoutes: (Set<String>) -> Unit,
    /** Показать на карте только отмеченные маршруты. */
    val picked: () -> Unit,
    val close: () -> Unit,
    val bottomPadding: PaddingValues,
)

// ─────────────────────────── Главная ───────────────────────────

@Composable
fun HomePanel(env: Env, tab: Int, onTab: (Int) -> Unit, here: Pair<Double, Double>) {
    Column(Modifier.fillMaxSize()) {
        Segments(listOf("Остановки", "Избранное", "Маршруты"), tab, Modifier.padding(horizontal = 16.dp), onTab)
        Spacer(Modifier.height(4.dp))
        val net = env.net
        if (net == null) { Note("Загружаем остановки…"); return }
        when (tab) {
            0 -> {
                val near = remember(net, here) { net.nearest(here.first, here.second, 25) }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = env.bottomPadding) {
                    if (near.isEmpty()) item { Note("Здесь остановок нет. Подвиньте карту или найдите остановку по названию.") }
                    items(near, key = { it.id }) { StopRow(env, it, meters(it.distanceTo(here.first, here.second))) }
                }
            }
            1 -> Favorites(env, net)
            else -> RoutePicker(env, net)
        }
    }
}

/** Что написать под названием остановки. */
private fun stopLine(s: Stop): String? = if (s.metro) "станция метро" else s.toward?.let { "в сторону: $it" }

/** Остановка со списком ближайших прибытий. */
@Composable
fun StopRow(env: Env, stop: Stop, distance: String?) {
    val next = remember(stop, env.arrivals, env.nowSec / 10) {
        env.arrivals.at(stop, env.nowSec).distinctBy { it.track.line }.take(4)
    }
    Column(Modifier.fillMaxWidth().clickable { env.openStop(stop) }.padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            TwoLines(stop.name, stopLine(stop), Modifier.weight(1f))
            if (distance != null) {
                Spacer(Modifier.width(12.dp))
                Text(distance, fontSize = 13.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = C.muted)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            if (next.isNotEmpty()) {
                for (a in next) Row(verticalAlignment = Alignment.CenterVertically) {
                    RouteBadge(a.track.vehicle.kind, a.track.vehicle.route)
                    Spacer(Modifier.width(6.dp))
                    Eta(a, small = true)
                }
            } else {
                for (r in routesAt(stop).take(8)) RouteBadge(r.kind, r.number, idle = true)
            }
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = C.line)
}

private fun routesAt(stop: Stop): List<RouteInfo> =
    stop.serves.map { it.route }.distinct().sortedWith(compareBy<RouteInfo> { it.kind.ordinal }.thenBy(routeOrder) { it.number })

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Favorites(env: Env, net: Network) {
    val stops = remember(net, env.favStops) { env.favStops.mapNotNull { net.stopByKey(it) }.distinct().sortedBy { it.name } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = env.bottomPadding) {
        if (stops.isEmpty() && env.favRoutes.isEmpty()) item {
            Note("Пока пусто. Нажмите звёздочку на остановке или маршруте — они появятся здесь вместе с временем прибытия.")
        }
        if (env.favRoutes.isNotEmpty()) item {
            SectionTitle("Маршруты")
            FlowRow(
                Modifier.padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (key in env.favRoutes.sortedWith(routeKeyOrder)) RouteRef.parse(key)?.let { r ->
                    RouteBadge(r.kind, r.route, Modifier.clip(RoundedCornerShape(8.dp)).clickable { env.openRoute(key, 0) }, big = true)
                }
            }
        }
        if (stops.isNotEmpty()) {
            item { SectionTitle("Остановки") }
            items(stops, key = { it.id }) { StopRow(env, it, null) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AllRoutes(env: Env, net: Network) {
    val live = remember(env.vehicles) { env.vehicles.groupingBy { it.routeKey.lowercase() }.eachCount() }
    // Город иногда показывает машины на маршрутах, которых нет в его же списке, — их тоже даём.
    val byKind = remember(net, live) {
        val known = net.routes.map { RouteRef(it.kind, it.number) }
        val keys = known.map { it.key.lowercase() }.toSet()
        val extra = env.vehicles.filter { it.routeKey.lowercase() !in keys }.map { RouteRef(it.kind, it.route) }
        (known + extra).distinct().groupBy { it.kind }.mapValues { (_, l) -> l.sortedWith(compareBy(routeOrder) { it.route }) }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = env.bottomPadding) {
        for (k in Kind.entries) {
            val list = byKind[k] ?: continue
            item(key = k) {
                val n = list.sumOf { live[it.key.lowercase()] ?: 0 }
                SectionTitle(k.plural + if (n > 0) " · ${plural(n, "машина", "машины", "машин")}" else "")
                FlowRow(
                    Modifier.padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (r in list) RouteBadge(
                        r.kind, r.route,
                        Modifier.clip(RoundedCornerShape(8.dp))
                            .clickable { env.openRoute(r.key, 0) }.heightIn(min = 40.dp),
                        idle = live.isNotEmpty() && r.key.lowercase() !in live,
                    )
                }
            }
        }
        if (live.isNotEmpty()) item { Note("Бледные — сейчас на линии никого нет.") }
    }
}

// ─────────────────────────── Остановка ───────────────────────────

@Composable
fun StopPanel(env: Env, stop: Stop) {
    val list = remember(stop, env.arrivals, env.nowSec / 10) { env.arrivals.at(stop, env.nowSec) }
    val groups = remember(list) { list.groupBy { it.track.line }.values.toList() }
    val silent = remember(groups, stop) {
        val lines = groups.map { it.first().track.line }
        stop.serves.filter { s -> !s.terminal && lines.none { it === s.line } }
            .sortedWith(compareBy<com.gaifd.kyivtransport.data.Serve> { it.route.kind.ordinal }.thenBy(routeOrder) { it.route.number })
    }
    val twins = remember(stop, env.net) {
        env.net?.served.orEmpty().filter { it !== stop && it.name == stop.name && it.toward != null && it.distanceTo(stop.lat, stop.lon) < 350 }
            .distinctBy { it.toward }.filter { it.toward != stop.toward }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = env.bottomPadding) {
        item {
            Row(Modifier.padding(start = 20.dp, end = 8.dp)) {
                TwoLines(stop.name, stopLine(stop), Modifier.weight(1f).padding(top = 6.dp), titleSize = 20)
                StarButton(stop.key in env.favStops) { env.toggleStop(stop) }
                PlainButton(Icons.Filled.Close, "Закрыть", onClick = env.close)
            }
            if (twins.isNotEmpty()) Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (t in twins) Text(
                    "⇄ ${t.toward}", fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(C.sunken).clickable { env.openStop(t) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                )
            }
        }
        if (groups.isEmpty()) item {
            Note(
                if (stop.metro) stop.serves.firstNotNullOfOrNull { s -> env.net?.metro?.line(s.route.number)?.note } ?: "Поездов сейчас нет: метро закрыто."
                else env.trouble ?: "В ближайший час сюда никто не едет, судя по данным города.",
            )
        }
        items(groups) { g -> ArrivalRow(env, g) }
        if (groups.isNotEmpty()) item {
            Note(
                if (stop.metro) "Время расчётное, по интервалам движения: поезд может прийти на пару минут раньше или позже."
                else "Время примерное: считаем по положению машин, расписания город в реальном времени не отдаёт.",
            )
        }
        if (silent.isNotEmpty()) {
            item { SectionTitle("Останавливаются, но сейчас не едут") }
            items(silent) { s ->
                Row(
                    Modifier.fillMaxWidth().clickable { env.openRoute(s.route.key, s.line.dir) }.padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RouteBadge(s.route.kind, s.route.number, idle = true)
                    Spacer(Modifier.width(14.dp))
                    Text(s.line.head, fontSize = 15.sp, color = C.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ArrivalRow(env: Env, group: List<Arrival>) {
    val a = group.first()
    val v = a.track.vehicle
    Row(
        Modifier.fillMaxWidth()
            // Поезд, который ещё не вышел на линию, на карте не показать — открываем саму линию.
            .clickable { if (env.arrivals.track(v.id) != null) env.openVehicle(v.id) else env.openRoute(a.track.route.key, a.track.line.dir) }
            .heightIn(min = 64.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RouteBadge(v.kind, v.route)
        Spacer(Modifier.width(14.dp))
        TwoLines(
            a.track.line.head,
            if (a.track.due != null) a.track.route.name.substringBefore(':') + " линия"
            else if (a.stopsLeft == 0) "следующая остановка" else "ещё ${plural(a.stopsLeft, "остановка", "остановки", "остановок")} до этой",
            Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Eta(a)
            val later = group.drop(1).take(2)
            if (later.isNotEmpty()) Text(
                "потом " + later.joinToString(", ") { "${it.minutes}" }, fontSize = 13.sp, color = C.muted, fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

// ─────────────────────────── Маршрут ───────────────────────────

@Composable
fun RoutePanel(env: Env, key: String, dir: Int, onDir: (Int) -> Unit) {
    val ref = RouteRef.parse(key) ?: return
    val info = env.net?.find(key)
    val line = info?.dirs?.let { d -> d.firstOrNull { it.dir == dir } ?: d.firstOrNull() }
    val count = env.vehicles.count { it.routeKey.equals(key, true) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = env.bottomPadding) {
        item {
            Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RouteBadge(ref.kind, ref.route, big = true)
                Spacer(Modifier.width(14.dp))
                TwoLines(
                    ref.kind.title,
                    when {
                        ref.kind == Kind.METRO -> if (count > 0) plural(count, "поезд", "поезда", "поездов") + " по графику" else "сейчас закрыта"
                        count > 0 -> "${plural(count, "машина", "машины", "машин")} на линии"
                        else -> env.trouble ?: "сейчас никого на линии"
                    },
                    Modifier.weight(1f),
                )
                StarButton(key in env.favRoutes) { env.toggleRoute(key) }
                PlainButton(Icons.Filled.Close, "Закрыть", onClick = env.close)
            }
            Spacer(Modifier.height(10.dp))
            if (info != null && info.dirs.size > 1) Segments(
                info.dirs.map { "→ ${it.head}" }, info.dirs.indexOf(line), Modifier.padding(horizontal = 16.dp),
            ) { onDir(info.dirs[it].dir) }
            Spacer(Modifier.height(8.dp))
            if (ref.kind == Kind.METRO) env.net?.metro?.line(ref.route)?.note?.let { Note(it) }
        }
        if (line == null) {
            item { Note("Город не отдаёт линию и остановки этого маршрута. Машины видны на карте.") }
        } else {
            // Машины — между остановками, к той, что у них следующая.
            val before = env.arrivals.onLine(line).groupBy { line.nextStop(it.meters) ?: line.stops.lastIndex }
            itemsIndexed(line.stops) { i, s ->
                before[i]?.sortedBy { it.meters }?.forEach { t -> OnWay(env, t) }
                TimelineRow(s, i, line, Color(ref.kind.colorOf(ref.route)), null) { env.openStop(s) }
            }
        }
    }
}

/** Машина на перегоне между остановками. */
@Composable
private fun OnWay(env: Env, t: Track) {
    val kind = t.vehicle.kind
    Row(
        Modifier.fillMaxWidth().clickable { env.openVehicle(t.vehicle.id) }.rail(Color(kind.colorOf(t.vehicle.route)), first = false, last = false, dot = false)
            .heightIn(min = 44.dp).padding(start = 12.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RouteBadge(kind, t.vehicle.route)
        Spacer(Modifier.width(12.dp))
        Text(vehicleLine(t.vehicle, env.nowSec), fontSize = 13.sp, color = C.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun vehicleLine(v: Vehicle, nowSec: Long) = listOfNotNull(
    v.board?.let { "борт $it" },
    v.speedKmh?.let { if (v.kind == Kind.METRO && it == 0f) "стоит на станции" else "${it.toInt()} км/ч" },
    if (v.kind == Kind.METRO) "по графику" else v.ageSec(nowSec)?.let { "${ago(it)} назад" },
).joinToString(" · ")

/** Вертикальная линия маршрута слева с кружком остановки. */
private fun Modifier.rail(color: Color, first: Boolean, last: Boolean, dot: Boolean) = drawBehind {
    val x = 41.dp.toPx()
    val mid = size.height / 2
    drawLine(color, Offset(x, if (first) mid else 0f), Offset(x, if (last) mid else size.height), 5.dp.toPx())
    if (dot) {
        val end = first || last
        drawCircle(color, (if (end) 9 else 7).dp.toPx(), Offset(x, mid))
        drawCircle(Color.White, (if (end) 5 else 3).dp.toPx(), Offset(x, mid))
    }
}

@Composable
private fun TimelineRow(stop: Stop, i: Int, line: RouteLine, color: Color, eta: Arrival?, first: Boolean = i == 0, onClick: () -> Unit) {
    val end = i == 0 || i == line.stops.lastIndex
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).rail(color, first, i == line.stops.lastIndex, true)
            .heightIn(min = 46.dp).padding(start = 82.dp, end = 20.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stop.name, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 19.sp,
            fontWeight = if (end) FontWeight.ExtraBold else FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (eta != null) { Spacer(Modifier.width(12.dp)); Eta(eta, small = true) }
    }
}

// ─────────────────────────── Машина ───────────────────────────

/** Рамка с бортовым номером, модель и чем эта машина удобна. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelLine(board: String?, m: Model?) {
    if (board == null && m == null) return
    FlowRow(
        Modifier.padding(start = 20.dp, end = 16.dp, top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (board != null) Text(
            board, Modifier.align(Alignment.CenterVertically).border(1.5.dp, C.text, RoundedCornerShape(7.dp)).padding(horizontal = 9.dp, vertical = 3.dp)
                .semantics { contentDescription = "Борт $board" },
            fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
        )
        if (m != null) {
            Text(
                listOfNotNull(m.name, m.year?.toString()).joinToString(" · "),
                Modifier.align(Alignment.CenterVertically).padding(horizontal = 2.dp), fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold,
            )
            if (m.lowFloor) Tag("низкий пол")
            if (m.articulated) Tag("гармошка")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowScope.Tag(text: String) = Text(
    text, Modifier.align(Alignment.CenterVertically).clip(RoundedCornerShape(8.dp)).background(C.sunken).padding(horizontal = 7.dp, vertical = 4.dp),
    fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1,
)

/** Номер маршрута и рядом — куда смотрит машина и как быстро едет. */
@Composable
private fun VehicleHead(v: Vehicle, onRoute: () -> Unit, onClose: () -> Unit) {
    Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1.15f).height(64.dp).clip(RoundedCornerShape(16.dp)).background(Color(v.kind.colorOf(v.route)))
                .clickable(onClick = onRoute).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            if (v.kind != Kind.METRO) {
                Icon(Ic.of(v.kind), null, tint = Color.White, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(8.dp))
            }
            Column {
                Text(v.route, color = Color.White, fontSize = 25.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Text(v.kind.title, color = Color.White, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        Spacer(Modifier.width(8.dp))
        Row(
            Modifier.weight(1f).height(64.dp).clip(RoundedCornerShape(16.dp)).background(C.sunken).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            v.bearing?.let {
                Icon(Ic.Heading, "Курс ${it.toInt()}°", tint = C.text, modifier = Modifier.size(26.dp).rotate(it))
                Spacer(Modifier.width(8.dp))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(v.speedKmh?.toInt()?.toString() ?: "—", fontSize = 25.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Text("км/ч", fontSize = 12.sp, lineHeight = 14.sp, color = C.muted, fontWeight = FontWeight.SemiBold)
            }
        }
        PlainButton(Icons.Filled.Close, "Закрыть", onClick = onClose)
    }
}

@Composable
fun VehiclePanel(env: Env, v: Vehicle) {
    val t = env.arrivals.track(v.id)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = env.bottomPadding) {
        item {
            VehicleHead(v, { env.openRoute(v.routeKey, t?.line?.dir ?: 0) }, env.close)
            ModelLine(v.board, env.net?.fleet?.of(v))
            Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    t?.line?.head?.let { "→ $it" } ?: "не на своём маршруте", Modifier.weight(1f),
                    fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(10.dp))
                val sec = v.ageSec(env.nowSec)
                val fresh = v.kind == Kind.METRO || (sec ?: 0) <= 120
                val label = if (v.kind == Kind.METRO) "по графику" else sec?.let { "${ago(it)} назад" }
                if (label != null) Text(
                    label, Modifier.clip(CircleShape).background(if (fresh) C.sunken else C.warnBg).padding(horizontal = 11.dp, vertical = 5.dp),
                    fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = if (fresh) C.muted else C.warn, maxLines = 1,
                )
            }
            val age = v.ageSec(env.nowSec) ?: 0
            if (age > 300) Text(
                "Машина не выходила на связь ${ago(age)} — сейчас она может быть в другом месте.",
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(C.warnBg).padding(12.dp),
                fontSize = 13.5.sp, lineHeight = 19.sp, color = C.warn, fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.padding(horizontal = 20.dp).fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(C.ink)
                    .clickable { env.openRoute(v.routeKey, t?.line?.dir ?: 0) },
                contentAlignment = Alignment.Center,
            ) { Text("Весь маршрут ${v.route}", color = C.onInk, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold) }
            Spacer(Modifier.height(12.dp))
        }
        if (t == null) {
            item { Note("Машина не на линии своего маршрута — едет в депо, в объезд, или город не отдаёт этот маршрут.") }
        } else {
            val from = t.line.nextStop(t.meters)
            if (from == null) item { Note("Машина на конечной.") } else {
                val rest = t.line.stops.drop(from)
                itemsIndexed(rest) { k, s ->
                    val i = from + k
                    TimelineRow(s, i, t.line, Color(v.kind.colorOf(v.route)), env.arrivals.eta(t, i, env.nowSec), first = k == 0) { env.openStop(s) }
                }
            }
        }
    }
}
