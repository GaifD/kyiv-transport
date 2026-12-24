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

    private fun start(light: Boolean, live: LiveState) {
        Live.show(live)
        val prefs = Prefs(rule.activity).apply { lat = 50.4501; lon = 30.5234; zoom = 16.0 }
        rule.setContent { KyivTheme(light) { AppScreen(prefs, if (light) 2 else 1) {} } }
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
        rule.onNodeWithText("МАЗ-215 · 2020").assertExists()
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
        rule.onNodeWithText("Выбрать").performClick()
        rule.onNodeWithContentDescription("Трамвай 11").performClick()
        rule.onNodeWithContentDescription("Трамвай 12").performClick()
        shot("12-pick")
        rule.onNodeWithText("Готово").performClick()
        shot("13-mine")
        assertEquals(setOf("1:11", "1:12"), Prefs(rule.activity).favorites)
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

    @Test fun dark() {
        start(false, full())
        shot("8-dark")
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
