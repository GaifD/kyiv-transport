package com.gaifd.kyivtransport

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.gaifd.kyivtransport.data.Live
import com.gaifd.kyivtransport.data.LiveState
import com.gaifd.kyivtransport.data.Prefs
import com.gaifd.kyivtransport.data.Release
import com.gaifd.kyivtransport.data.Routes
import com.gaifd.kyivtransport.data.UpdateState
import com.gaifd.kyivtransport.data.Updater
import com.gaifd.kyivtransport.ui.AppScreen
import com.gaifd.kyivtransport.ui.KyivTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import java.time.LocalDateTime
import java.time.ZoneId
import com.gaifd.kyivtransport.data.Kind
import com.gaifd.kyivtransport.data.routeOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Проходит по экранам и складывает скриншоты в app/build/screens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-420dpi")
class ScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String) {
        rule.waitForIdle()
        Thread.sleep(300)
        rule.waitForIdle()
        rule.runOnIdle {
            val v = rule.activity.window.decorView
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(b))
            File("build/screens").mkdirs()
            File("build/screens/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun start(light: Boolean, live: LiveState, clock: () -> Long = System::currentTimeMillis) {
        Live.show(live)
        val prefs = Prefs(rule.activity).apply { lat = 50.4501; lon = 30.5234; zoom = 16.0 }
        rule.setContent { KyivTheme(light) { AppScreen(prefs, if (light) 2 else 1, clock) {} } }
        rule.waitUntil(20_000) { Routes.network.value != null }
        rule.waitForIdle()
    }

    private fun full() = LiveState(Fake.vehicles(), System.currentTimeMillis())

    @Test fun walk() {
        start(true, full())
        shot("1-home")
        rule.onAllNodesWithText("в сторону", substring = true).onFirst().performClick()
        shot("2-stop")
        rule.onAllNodesWithText("до этой", substring = true).onFirst().performClick()
        shot("3-vehicle")
        rule.onNodeWithText("низкий пол").assertExists()
        rule.onNodeWithText("гармошка").assertExists()
        rule.onNodeWithText("Весь маршрут", substring = true).performClick()
        shot("4-route")
        rule.onNodeWithContentDescription("В избранное").performClick()
        rule.onNodeWithContentDescription("Закрыть").performClick()
        rule.onNodeWithText("Избранное").performClick()
        shot("5-favorites")
        rule.onNodeWithText("Остановка или маршрут").performClick()
        shot("6-search")
        rule.onNode(hasSetTextAction()).performTextInput("контрактов")
        shot("7-found")
    }

    @Test fun pickMine() {
        start(true, full())
        rule.onNodeWithText("Маршруты").performClick()
        val tram = Fake.net.routes.filter { it.kind == Kind.TRAM }.sortedWith(compareBy(routeOrder) { it.number }).take(2).map { it.number }
        for (n in tram) rule.onNodeWithContentDescription("Отметить Трамвай $n").performClick()
        shot("12-pick")
        rule.onNodeWithText("Метро").performClick()
        shot("20-pick-metro")
        rule.onNodeWithText("Очистить").performClick()
        assertTrue(Prefs(rule.activity).favorites.isEmpty())
        rule.onNodeWithText("Вернуть").performClick()
        rule.onNodeWithText("Отмечено: 2").assertExists()
        rule.onNodeWithText("На карту").performClick()
        shot("13-mine")
        assertEquals(tram.map { "1:$it" }.toSet(), Prefs(rule.activity).favorites)
        rule.onNodeWithContentDescription("Трамвай ${tram[0]}:", substring = true).assertExists()
        assertTrue(Prefs(rule.activity).onlyMine)
        rule.onNodeWithText("Мои").performClick()
        rule.waitForIdle()
        assertFalse(Prefs(rule.activity).onlyMine)
    }

    @Test fun update() {
        val r = Release(999, "9.9.0", "- Уведомления о прибытии\n- Мелкие исправления", 1000, "0".repeat(64))
        Updater.show(UpdateState.Available(r))
        start(true, full())
        shot("14-update")
        Updater.show(UpdateState.Loading(r, 42))
        shot("15-loading")
        rule.onNodeWithText("42 %").assertExists()
        rule.onNodeWithContentDescription("Настройки").performClick()
        rule.onNodeWithText("Вышла 9.9.0").assertExists()
        assertEquals(0, Prefs(rule.activity).skippedVersion)
        Updater.show(UpdateState.Latest)
    }

    /** Вторник, 14:00: поезда идут, все три линии открыты, зелёная — только по правому берегу. */
    @Test fun metro() {
        val base = LocalDateTime.parse("2026-12-22T14:00").atZone(ZoneId.of("Europe/Kiev")).toEpochSecond() * 1000
        val started = System.currentTimeMillis()
        start(true, full()) { base + System.currentTimeMillis() - started }
        rule.onNodeWithContentDescription("Метро").performClick()
        shot("16-metro")
        rule.onNodeWithContentDescription("Скрыть линию М3").performClick()
        rule.onNodeWithContentDescription("Скрыть линию М2").performClick()
        assertEquals(setOf("М1"), Prefs(rule.activity).metroLines)
        shot("17-metro-red")
        rule.onNodeWithText("Академмістечко").performClick()
        shot("18-metro-line")
        rule.onAllNodesWithText("по графику", substring = true)[1].performClick()
        rule.onNodeWithText("Весь маршрут М1").assertExists()
        shot("19-metro-train")
    }

    @Test fun dark() {
        start(false, full())
        shot("8-dark")
        rule.onNodeWithContentDescription("Метро").performClick()
        shot("21-dark-metro")
        rule.onNodeWithContentDescription("Закрыть").performClick()
        rule.onAllNodesWithText("в сторону", substring = true).onFirst().performClick()
        shot("9-dark-stop")
    }

    @Test fun offline() {
        start(true, LiveState(error = "Нет интернета"))
        shot("10-offline")
        rule.onAllNodesWithText("в сторону", substring = true).onFirst().performClick()
        shot("11-offline-stop")
    }
}
