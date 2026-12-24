package com.gaifd.kyivtransport.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gaifd.kyivtransport.data.Kind
import com.gaifd.kyivtransport.data.Network
import com.gaifd.kyivtransport.data.RouteRef
import com.gaifd.kyivtransport.data.Vehicle
import com.gaifd.kyivtransport.data.routeKeyOrder
import com.gaifd.kyivtransport.data.routeOrder

/** Цвета, по которым свои маршруты различают на карте: на каждом читается белый номер. */
private val MINE = intArrayOf(
    0xFF7B3FE4.toInt(), 0xFFC2185B.toInt(), 0xFF00808C.toInt(), 0xFFC4500C.toInt(), 0xFF2468E5.toInt(),
    0xFF0B7F5C.toInt(), 0xFFD93A40.toInt(), 0xFF8A5A24.toInt(), 0xFF4650C8.toInt(), 0xFF5E7A0A.toInt(),
)

/** Каждому выбранному маршруту — свой цвет; пока их не больше десяти, цвета не повторяются. */
fun mineColors(keys: Set<String>): Map<String, Int> {
    val used = HashSet<Int>()
    return keys.sortedWith(routeKeyOrder).associateWith { key ->
        val ref = RouteRef.parse(key)
        if (ref?.kind == Kind.METRO) return@associateWith ref.kind.colorOf(ref.route)
        val from = Math.floorMod(key.hashCode(), MINE.size)
        val i = MINE.indices.map { (from + it) % MINE.size }.firstOrNull { it !in used } ?: from
        used.add(i)
        MINE[i]
    }
}

/** Карточка маршрута: цветной номер, конечные, что сейчас, и галочка. */
@Composable
fun RouteCard(
    kind: Kind, number: String, color: Int, ends: Pair<String, String>?, status: String,
    chips: List<String>, checked: Boolean, checkLabel: String, onCheck: () -> Unit, onClick: () -> Unit,
    dim: Boolean = false, note: String? = null,
) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(16.dp)).background(C.sunken).clickable(onClick = onClick),
    ) {
        Column(
            Modifier.width(92.dp).fillMaxHeight().background(if (dim) Color(0xFF7A8594) else Color(color)).padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Text(kind.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(number, color = Color.White, fontSize = if (number.length > 4) 22.sp else 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp, top = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (ends != null) for ((name, dot) in listOf(ends.first to Color(0xFF2468E5), ends.second to Color(0xFF18A558))) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(dot))
                    Spacer(Modifier.width(8.dp))
                    Text(name, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(status, fontSize = 13.sp, lineHeight = 17.sp, color = if (dim) C.muted else C.live, fontWeight = FontWeight.Bold)
            if (chips.isNotEmpty()) Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (t in chips) Text(
                    t, Modifier.clip(RoundedCornerShape(8.dp)).background(C.surface).padding(horizontal = 8.dp, vertical = 3.dp),
                    fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = C.muted, maxLines = 1,
                )
            }
            if (note != null) Text(note, Modifier.padding(top = 2.dp), fontSize = 12.5.sp, lineHeight = 17.sp, color = C.warn, fontWeight = FontWeight.SemiBold)
        }
        Box(
            Modifier.fillMaxHeight().width(56.dp).clickable(role = Role.Checkbox, onClick = onCheck)
                .semantics { contentDescription = checkLabel },
            contentAlignment = Alignment.Center,
        ) {
            val box = RoundedCornerShape(7.dp)
            Box(
                Modifier.size(26.dp).clip(box).then(if (checked) Modifier.background(C.ink) else Modifier.border(2.dp, C.muted, box)),
                contentAlignment = Alignment.Center,
            ) { if (checked) Icon(Ic.Check, null, tint = C.onInk, modifier = Modifier.size(20.dp)) }
        }
    }
}

/** Список всех маршрутов по видам: отмечаем свои и смотрим только их. */
@Composable
fun RoutePicker(env: Env, net: Network) {
    val kinds = listOf(Kind.TRAM, Kind.TROLLEY, Kind.BUS, Kind.METRO)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val kind = kinds[tab]
    val live = remember(env.vehicles) { env.vehicles.groupingBy { it.routeKey.lowercase() }.eachCount() }
    // Город иногда показывает машины на маршрутах, которых нет в его же списке, — их тоже даём.
    val list = remember(net, live.keys, kind) {
        val known = net.routes.filter { it.kind == kind }.map { RouteRef(kind, it.number) }
        val keys = known.map { it.key.lowercase() }.toSet()
        val extra = env.vehicles.filter { it.kind == kind && it.routeKey.lowercase() !in keys }.map { RouteRef(kind, it.route) }
        (known + extra).distinct().sortedWith(compareBy(routeOrder) { it.route })
    }
    val picked = remember(env.favRoutes) { env.favRoutes.mapNotNull { RouteRef.parse(it) }.groupingBy { it.kind }.eachCount() }
    val anyLive = live.isNotEmpty()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            kinds.forEachIndexed { i, k ->
                val on = i == tab
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (on) Color(k.color) else C.sunken)
                        .clickable(role = Role.Tab) { tab = i }.padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val ink = if (on) Color.White else C.muted
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Ic.of(k), null, tint = ink, modifier = Modifier.size(22.dp))
                        picked[k]?.let {
                            Spacer(Modifier.width(5.dp))
                            Text(
                                "$it", Modifier.clip(CircleShape).background(C.sun).padding(horizontal = 6.dp),
                                color = Color(0xFF141A24), fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.ExtraBold,
                            )
                        }
                    }
                    Text(k.title, color = ink, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
        Row(Modifier.padding(start = 20.dp, end = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val n = env.favRoutes.size
            // Отмеченные — это ещё и «Избранное»: даём передумать.
            var cleared by remember { mutableStateOf(emptySet<String>()) }
            Text(
                if (n == 0) "Отметьте свои маршруты" else "Отмечено: $n", Modifier.weight(1f),
                fontSize = 14.sp, color = C.muted, fontWeight = FontWeight.SemiBold,
            )
            if (n == 0 && cleared.isNotEmpty()) Text(
                "Вернуть", Modifier.clip(RoundedCornerShape(12.dp)).clickable { env.setRoutes(cleared) }.padding(horizontal = 12.dp, vertical = 11.dp),
                fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.text,
            )
            if (n > 0) {
                Text(
                    "Очистить", Modifier.clip(RoundedCornerShape(12.dp)).clickable { cleared = env.favRoutes; env.setRoutes(emptySet()) }.padding(horizontal = 12.dp, vertical = 11.dp),
                    fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.muted,
                )
                Text(
                    "На карту", Modifier.clip(RoundedCornerShape(12.dp)).background(C.ink).clickable(onClick = env.picked)
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    color = C.onInk, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold,
                )
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = env.bottomPadding) {
            items(list, key = { it.key }) { r ->
                val info = net.find(r.key)
                val n = live[r.key.lowercase()] ?: 0
                val on = r.key in env.favRoutes
                RouteCard(
                    kind, r.route, kind.colorOf(r.route),
                    info?.dirs?.first()?.let { it.stops.first().name to it.head },
                    when {
                        kind == Kind.METRO -> if (n > 0) plural(n, "поезд", "поезда", "поездов") + " по графику" else "сейчас закрыто"
                        n > 0 -> plural(n, "машина", "машины", "машин") + " на линии"
                        anyLive && env.trouble == null -> "сейчас никого на линии"
                        else -> "нет данных о машинах"
                    },
                    info?.dirs.orEmpty().take(2).mapIndexed { i, d -> (if (i == 0) "→ " else "← ") + meters(d.length) },
                    on, (if (on) "Убрать " else "Отметить ") + "${kind.title} ${r.route}",
                    { env.toggleRoute(r.key) }, { env.openRoute(r.key, 0) },
                    dim = n == 0,
                )
            }
        }
    }
}

/** Полоса справа на карте: свои маршруты их цветами и сколько машин на каждом. */
@Composable
fun MineStrip(keys: Set<String>, colors: Map<String, Int>, vehicles: List<Vehicle>, maxHeight: Dp, modifier: Modifier = Modifier, onOpen: (String) -> Unit) {
    val count = remember(vehicles, keys) { vehicles.groupingBy { it.routeKey }.eachCount() }
    val shape = RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp)
    Column(
        modifier.width(72.dp).heightIn(max = maxHeight).shadow(6.dp, shape).clip(shape).background(C.surface).verticalScroll(rememberScrollState()),
    ) {
        for (key in keys.sortedWith(routeKeyOrder)) {
            val r = RouteRef.parse(key) ?: continue
            val n = count[key] ?: 0
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(key) }.heightIn(min = 52.dp).padding(start = 8.dp, end = 6.dp)
                    .semantics(mergeDescendants = true) { contentDescription = "${r.kind.title} ${r.route}: $n на карте" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(4.dp, 30.dp).clip(CircleShape).background(if (n > 0) Color(colors[key] ?: r.kind.color) else C.line))
                Spacer(Modifier.width(6.dp))
                Column {
                    Text(
                        r.route, fontSize = 18.sp, lineHeight = 21.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                        color = if (n > 0) C.text else C.muted,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Ic.of(r.kind), null, tint = C.muted, modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("$n", fontSize = 12.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, color = C.muted)
                    }
                }
            }
        }
    }
}
