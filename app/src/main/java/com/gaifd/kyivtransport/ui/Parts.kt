package com.gaifd.kyivtransport.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gaifd.kyivtransport.data.Arrival
import com.gaifd.kyivtransport.data.Kind

/** Табличка маршрута: значок вида и номер. */
@Composable
fun RouteBadge(kind: Kind, number: String, modifier: Modifier = Modifier, big: Boolean = false, idle: Boolean = false) {
    Row(
        modifier
            .alpha(if (idle) 0.45f else 1f)
            .clip(RoundedCornerShape(if (big) 12.dp else 8.dp))
            .background(Color(kind.colorOf(number)))
            .heightIn(min = if (big) 44.dp else 30.dp)
            .widthIn(min = if (big) 76.dp else 58.dp)
            .padding(horizontal = if (big) 10.dp else 7.dp)
            .semantics(mergeDescendants = true) { contentDescription = "${kind.title} $number" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        // «М1» и без значка понятно, что метро.
        if (kind != Kind.METRO) {
            Icon(Ic.of(kind), null, tint = Color.White, modifier = Modifier.size(if (big) 22.dp else 16.dp))
            Spacer(Modifier.width(if (big) 6.dp else 4.dp))
        }
        Text(number, color = Color.White, fontSize = if (big) 22.sp else 15.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
    }
}

@Composable
fun CircleButton(icon: ImageVector, desc: String, tint: Color = C.text, size: Dp = 48.dp, onClick: () -> Unit) {
    Box(
        Modifier.size(size).shadow(6.dp, CircleShape).clip(CircleShape).background(C.surface).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = tint, modifier = Modifier.size(22.dp)) }
}

/** Кнопка-значок на панели, без фона. */
@Composable
fun PlainButton(icon: ImageVector, desc: String, tint: Color = C.muted, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = tint, modifier = Modifier.size(24.dp))
    }
}

@Composable
fun StarButton(on: Boolean, onClick: () -> Unit) = PlainButton(
    if (on) Icons.Filled.Star else Ic.StarOutline,
    if (on) "Убрать из избранного" else "В избранное",
    if (on) C.sun else C.muted, onClick,
)

/** Переключатель из нескольких равных частей. */
@Composable
fun Segments(items: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.sunken).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEachIndexed { i, s ->
            val on = i == selected
            Box(
                Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (on) C.ink else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(i) }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    s, fontSize = 13.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    color = if (on) C.onInk else C.muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp), fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)

@Composable
fun Note(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(horizontal = 20.dp, vertical = 10.dp), fontSize = 14.sp, lineHeight = 20.sp, color = C.muted)

/** «3 мин», крупно; скоро прибывающие — зелёным. */
@Composable
fun Eta(a: Arrival, small: Boolean = false) {
    val soon = a.minutes <= 2
    Text(
        etaText(a),
        fontSize = if (small) 14.sp else 19.sp,
        fontWeight = if (small) FontWeight.Bold else FontWeight.ExtraBold,
        color = if (soon) C.live else C.text, maxLines = 1,
    )
}

fun etaText(a: Arrival) = if (a.seconds < 45) "сейчас" else "${a.minutes.coerceAtLeast(1)} мин"

fun ago(sec: Long): String = when {
    sec < 60 -> "$sec с"
    sec < 3600 -> "${sec / 60} мин"
    else -> "${sec / 3600} ч"
}

fun meters(m: Double) = if (m < 950) "${(m / 10).toInt() * 10} м" else "%.1f км".format(m / 1000).replace('.', ',')

fun plural(n: Int, one: String, few: String, many: String) = "$n " + when {
    n % 100 in 11..14 -> many
    n % 10 == 1 -> one
    n % 10 in 2..4 -> few
    else -> many
}

/** Название и мелкая строка под ним. */
@Composable
fun TwoLines(title: String, sub: String?, modifier: Modifier = Modifier, titleSize: Int = 16) {
    Column(modifier) {
        Text(title, fontSize = titleSize.sp, lineHeight = (titleSize + 5).sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (sub != null) Text(sub, fontSize = 13.sp, lineHeight = 18.sp, color = C.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
