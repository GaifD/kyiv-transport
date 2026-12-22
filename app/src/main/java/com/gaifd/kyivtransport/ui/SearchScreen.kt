package com.gaifd.kyivtransport.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gaifd.kyivtransport.data.Search

@Composable
fun SearchScreen(env: Env, here: Pair<Double, Double>, initial: String = "", onClose: () -> Unit) {
    var query by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val search = remember(env.net) { env.net?.let { Search(it) } }
    val found = remember(search, query, here) { search?.find(query, here.first, here.second) }

    Column(Modifier.fillMaxSize().background(C.surface).statusBarsPadding().imePadding()) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            PlainButton(Icons.AutoMirrored.Filled.ArrowBack, "Назад", C.text, onClose)
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(C.sunken).padding(start = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Остановка или номер маршрута", color = C.muted, fontSize = 16.sp)
                    BasicTextField(
                        query, { query = it.take(40) }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                        textStyle = TextStyle(fontFamily = Manrope, fontSize = 16.sp, color = C.text, fontWeight = FontWeight.SemiBold),
                        cursorBrush = SolidColor(C.text),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            val f = found ?: return@KeyboardActions
                            if (f.routes.size + f.stops.size == 1 || f.stops.isEmpty() && f.routes.isNotEmpty()) {
                                f.routes.firstOrNull()?.let { env.openRoute(it.key, 0) } ?: env.openStop(f.stops.first())
                            }
                        }),
                    )
                }
                if (query.isNotEmpty()) PlainButton(Icons.Filled.Close, "Очистить") { query = "" } else Spacer(Modifier.width(12.dp))
            }
            Spacer(Modifier.width(8.dp))
        }
        if (query.isBlank()) {
            env.net?.let { AllRoutes(env, it) }
        } else if (found != null) LazyColumn(Modifier.fillMaxSize(), contentPadding = env.bottomPadding) {
            if (found.routes.isEmpty() && found.stops.isEmpty()) item { Note("Ничего не нашлось. Проверьте номер или начните вводить название остановки.") }
            items(found.routes) { r ->
                Row(
                    Modifier.fillMaxWidth().clickable { env.openRoute(r.key, 0) }.padding(horizontal = 20.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RouteBadge(r.kind, r.number)
                    Spacer(Modifier.width(14.dp))
                    Text(r.name.ifBlank { r.kind.title }, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                }
            }
            items(found.stops, key = { it.id }) { StopRow(env, it, meters(it.distanceTo(here.first, here.second))) }
        }
    }
}
