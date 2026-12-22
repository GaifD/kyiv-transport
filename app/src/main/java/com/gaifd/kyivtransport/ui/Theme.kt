package com.gaifd.kyivtransport.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.gaifd.kyivtransport.R

/**
 * Интерфейс нейтральный, цвет несёт смысл: красный — трамвай, синий — троллейбус, зелёный — автобус,
 * жёлтый (как киевские трамваи) — то, что выбрано или в избранном.
 */
@Immutable
data class Palette(
    val light: Boolean,
    /** Фон панелей. */
    val surface: Color,
    /** Поля, плитки и кнопки на панели. */
    val sunken: Color,
    val line: Color,
    val text: Color,
    val muted: Color,
    /** Главная кнопка. */
    val ink: Color,
    val onInk: Color,
    /** Звезда и выбранное. */
    val sun: Color,
    /** «Скоро» и «данные свежие». */
    val live: Color,
    val warn: Color,
    val warnBg: Color,
)

val LightPalette = Palette(
    light = true,
    surface = Color(0xFFFFFFFF),
    sunken = Color(0xFFF1F3F6),
    line = Color(0xFFE3E7EC),
    text = Color(0xFF141A24),
    muted = Color(0xFF5B6675),
    ink = Color(0xFF141A24),
    onInk = Color(0xFFFFFFFF),
    sun = Color(0xFFF2A900),
    live = Color(0xFF0B7F5C),
    warn = Color(0xFF8F4E00),
    warnBg = Color(0xFFFFF0D9),
)

val DarkPalette = Palette(
    light = false,
    surface = Color(0xFF161B24),
    sunken = Color(0xFF222936),
    line = Color(0xFF2C3442),
    text = Color(0xFFF0F3F8),
    muted = Color(0xFF9CA8B8),
    ink = Color(0xFFF0F3F8),
    onInk = Color(0xFF161B24),
    sun = Color(0xFFFFC933),
    live = Color(0xFF4FD1A1),
    warn = Color(0xFFFFC27A),
    warnBg = Color(0xFF3A2C18),
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

val C: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current

@OptIn(ExperimentalTextApi::class)
val Manrope = FontFamily(
    listOf(400, 500, 600, 700, 800).map { w ->
        Font(R.font.manrope, weight = FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    }
)

@Composable
fun KyivTheme(light: Boolean, content: @Composable () -> Unit) {
    val p = if (light) LightPalette else DarkPalette
    val base = if (light) lightColorScheme() else darkColorScheme()
    val scheme = base.copy(
        primary = p.ink, onPrimary = p.onInk, background = p.surface, onBackground = p.text,
        surface = p.surface, onSurface = p.text, surfaceVariant = p.sunken, onSurfaceVariant = p.muted, outline = p.line,
        surfaceContainerLow = p.surface, surfaceContainer = p.surface, surfaceContainerHigh = p.surface,
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalPalette provides p,
            LocalTextStyle provides TextStyle(fontFamily = Manrope, color = p.text),
            content = content,
        )
    }
}
