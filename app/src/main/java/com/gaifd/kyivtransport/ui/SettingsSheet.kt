package com.gaifd.kyivtransport.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gaifd.kyivtransport.data.Debug
import com.gaifd.kyivtransport.data.Feed
import com.gaifd.kyivtransport.data.Kind
import com.gaifd.kyivtransport.data.Network
import com.gaifd.kyivtransport.data.UpdateState

@Composable
fun SettingsContent(
    update: UpdateState,
    theme: Int, onTheme: (Int) -> Unit,
    layer: MapLayer, onLayer: (MapLayer) -> Unit,
    net: Network?, debug: Debug?, nowSec: Long,
    onRefresh: () -> Unit, onCopy: (String) -> Unit,
) {
    var details by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
        SectionTitle("Тема")
        Segments(listOf("Как в системе", "Тёмная", "Светлая"), theme, Modifier.padding(horizontal = 16.dp), onTheme)
        SectionTitle("Карта")
        Segments(MapLayer.entries.map { it.title }, layer.ordinal, Modifier.padding(horizontal = 16.dp)) { onLayer(MapLayer.of(it)) }
        SectionTitle("О приложении")
        UpdateRow(update)
        val date = net?.version?.takeIf { it.length == 8 }?.let { "${it.drop(6)}.${it.substring(4, 6)}.${it.take(4)}" }
        Note(
            (date?.let { "Маршруты от $it.\n" } ?: "") +
                "Машины и их модели — портал открытых данных Киева (data.kyivcity.gov.ua), КП «Київпастранс». " +
                "Линии и остановки — © участники OpenStreetMap (ODbL) и данные города. " +
                "Время прибытия приложение считает само. Поезда метро расставлены по графику, а не по датчикам.",
        )
        Text(
            if (details) "Скрыть диагностику" else "Диагностика",
            Modifier.padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp)).clickable { details = !details }.padding(12.dp),
            fontSize = 14.sp, fontWeight = FontWeight.Bold,
        )
        if (details) Diagnostics(debug, nowSec, onRefresh, onCopy)
    }
}

@Composable
private fun Diagnostics(debug: Debug?, nowSec: Long, onRefresh: () -> Unit, onCopy: (String) -> Unit) {
    val lines = buildList {
        add("Обновление" to "каждые ${MainActivity.REFRESH_MS / 1000} с, пока приложение открыто")
        if (debug == null) add("Статус" to "ещё не запрашивали") else {
            add("Статус" to if (debug.ok) "получено" else "ошибка")
            add("Запрос" to "${ago((nowSec - debug.at / 1000).coerceAtLeast(0))} назад, ${debug.ms} мс")
            add("HTTP" to if (debug.httpCode > 0) debug.httpCode.toString() else "—")
            if (debug.ok) {
                add("Формат" to "${debug.format}, ${debug.bytes / 1024} КБ")
                add("Машин" to debug.count.toString())
                add("По видам" to Kind.entries.filter { (debug.kinds[it] ?: 0) > 0 }.joinToString(", ") { "${it.plural.lowercase()} ${debug.kinds[it]}" })
                add("С временем" to "${debug.withTs}")
                add("Со скоростью" to "${debug.withSpeed}")
                add("С курсом" to "${debug.withBearing}")
                debug.feedTs?.let { add("Время фида" to "${ago((nowSec - it).coerceAtLeast(0))} назад") }
            }
            debug.message?.let { add("Ошибка" to it) }
        }
    }
    Column(Modifier.padding(horizontal = 20.dp)) {
        for ((k, v) in lines) Row(Modifier.padding(vertical = 3.dp)) {
            Text(k, Modifier.width(120.dp), fontSize = 13.sp, color = C.muted)
            Text(v, fontSize = 13.sp)
        }
        if (!debug?.preview.isNullOrEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                debug!!.preview, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.sunken).padding(10.dp),
                fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, color = C.muted,
            )
        }
        Row {
            TextButton(onClick = onRefresh) { Text("Обновить", color = C.text, fontWeight = FontWeight.Bold) }
            TextButton(onClick = {
                onCopy(lines.joinToString("\n") { (k, v) -> "$k: $v" } + "\nURL: ${Feed.REALTIME_URL}\n${debug?.preview.orEmpty()}")
            }) { Text("Копировать", color = C.text, fontWeight = FontWeight.Bold) }
        }
    }
}
