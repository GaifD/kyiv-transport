package com.gaifd.kyivtransport.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gaifd.kyivtransport.BuildConfig
import com.gaifd.kyivtransport.data.Release
import com.gaifd.kyivtransport.data.UpdateState
import com.gaifd.kyivtransport.data.Updater

/** О какой версии сейчас речь; null — предлагать нечего. */
fun UpdateState.release(): Release? = when (this) {
    is UpdateState.Available -> release
    is UpdateState.Loading -> release
    is UpdateState.Ready -> release
    is UpdateState.Failed -> release
    else -> null
}

/** Карточка на карте: «Вышла версия…». */
@Composable
fun UpdateCard(s: UpdateState, onLater: () -> Unit) {
    val r = s.release() ?: return
    Row(
        Modifier.padding(horizontal = 12.dp).fillMaxWidth().shadow(8.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp))
            .background(C.surface).padding(start = 18.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Вышла версия ${r.name}", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                if (s is UpdateState.Failed) s.message else r.notes.replace(Regex("(?m)^- "), ""),
                fontSize = 13.sp, lineHeight = 18.sp, color = if (s is UpdateState.Failed) C.warn else C.muted,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        UpdateButton(s)
        PlainButton(Icons.Filled.Close, "Позже", onClick = onLater)
    }
}

/** Кнопка следующего шага: проверить, скачать, установить. */
@Composable
fun UpdateButton(s: UpdateState) {
    val ctx = LocalContext.current
    val (label, action) = when (s) {
        is UpdateState.Available -> "Обновить" to { Updater.download(ctx.applicationContext, s.release) }
        is UpdateState.Loading -> "${s.percent} %" to null
        is UpdateState.Ready -> "Установить" to { Updater.install(ctx, s.release, s.file) }
        is UpdateState.Failed -> "Ещё раз" to {
            s.release?.let { Updater.download(ctx.applicationContext, it) } ?: Updater.check(ctx.applicationContext, true)
        }
        UpdateState.Checking -> "Проверяем…" to null
        UpdateState.Idle, UpdateState.Latest -> "Проверить" to { Updater.check(ctx.applicationContext, true) }
    }
    val on = action != null
    Box(
        Modifier.clip(RoundedCornerShape(12.dp)).background(if (on) C.ink else C.sunken)
            .clickable(enabled = on) { action?.invoke() }.heightIn(min = 44.dp).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (on) C.onInk else C.muted, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1) }
}

/** Строка в настройках. */
@Composable
fun UpdateRow(s: UpdateState) {
    Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        TwoLines(
            "Версия ${BuildConfig.VERSION_NAME}",
            when (s) {
                UpdateState.Latest -> "Это последняя версия"
                is UpdateState.Failed -> s.message
                else -> s.release()?.let { "Вышла ${it.name}" }
            },
            Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        UpdateButton(s)
    }
}
