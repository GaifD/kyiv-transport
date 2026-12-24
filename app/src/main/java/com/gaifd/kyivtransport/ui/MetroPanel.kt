package com.gaifd.kyivtransport.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaifd.kyivtransport.data.Kind
import com.gaifd.kyivtransport.data.MetroLine
import com.gaifd.kyivtransport.data.ServiceTime
import kotlin.math.roundToInt

private fun clock(sec: Int) = "%d:%02d".format(sec / 3600 % 24, sec % 3600 / 60)

/** Режим метро: выбираем линии и смотрим, где какой поезд. */
@Composable
fun MetroPanel(env: Env, shown: Set<String>, onToggle: (String) -> Unit) {
    val metro = env.net?.metro
    val trains = env.vehicles.filter { it.kind == Kind.METRO }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = env.bottomPadding) {
        item {
            Row(Modifier.padding(start = 20.dp, end = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TwoLines(
                    "Метро",
                    if (trains.isEmpty()) "сейчас закрыто" else plural(trains.size, "поезд", "поезда", "поездов") + " сейчас, места — расчёт по графику",
                    Modifier.weight(1f), titleSize = 20,
                )
                PlainButton(Icons.Filled.Close, "Закрыть", onClick = env.close)
            }
        }
        if (metro == null) item { Note("Загружаем график метро…") } else {
            items(metro.lines, key = { it.route.number }) { l ->
                val n = trains.count { it.route == l.route.number }
                val on = l.route.number in shown
                RouteCard(
                    Kind.METRO, l.route.number, Kind.METRO.colorOf(l.route.number),
                    l.route.dirs[0].stops.let { it.first().name to it.last().name },
                    if (n == 0) "сейчас закрыта" else "${plural(n, "поезд", "поезда", "поездов")}, каждые ${interval(l, env.nowSec)}",
                    listOf("${clock(l.dirs.minOf { it.first })} – ${clock(l.dirs.minOf { it.last })} с конечных"),
                    on, (if (on) "Скрыть линию " else "Показать линию ") + l.route.number,
                    { onToggle(l.route.number) }, { env.openRoute(l.route.key, 0) },
                    dim = n == 0, note = l.note,
                )
            }
            item {
                Note(
                    "Метро не сообщает, где поезда на самом деле, и поминутного графика не публикует. Мы расставляем их по первому и последнему " +
                        "поезду, времени хода и интервалам по часам, поэтому настоящий поезд может быть на пару минут раньше или позже. " +
                        "Остановку движения во время тревоги приложение не видит.",
                )
            }
        }
    }
}

private fun interval(l: MetroLine, nowSec: Long): String {
    val t = ServiceTime.of(nowSec)
    val m = l.dirs.map { it.headway(t.sec, t.rest) / 60 }.average()
    val half = (m * 2).roundToInt()
    return if (half % 2 == 0) "${half / 2} мин" else "${half / 2},5 мин"
}
