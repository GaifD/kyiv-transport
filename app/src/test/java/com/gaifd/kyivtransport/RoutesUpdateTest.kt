package com.gaifd.kyivtransport

import androidx.test.core.app.ApplicationProvider
import com.gaifd.kyivtransport.data.Routes
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoutesUpdateTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val text = GZIPInputStream(File("src/main/assets/routes.bin").inputStream()).use { it.readBytes().toString(Charsets.UTF_8) }

    private fun gz(s: String) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(s.toByteArray()) } }.toByteArray()
    private fun dated(date: String) = text.replaceFirst(Fake.net.built, date)

    /** Свежие данные без маршрута 1_36 и с новым маршрутом. */
    private fun changed() = dated("2099-01-01").replaceFirst("\"1_36\":", "\"1_999\":")

    private fun reload() = runBlocking { Routes.load(ctx); Routes.network.value!! }

    @After fun clean() = Routes.reset(ctx)

    @Test fun freshRoutesReplaceBundled() {
        Routes.reset(ctx)
        val old = reload()
        assertTrue(Routes.accept(ctx, gz(changed()), old))
        Routes.apply { val f = File(ctx.filesDir, "routes.bin").readBytes(); reset(ctx); File(ctx.filesDir, "routes.bin").writeBytes(f) }
        val net = reload()
        assertEquals("2099-01-01", net.built)
        assertNotNull(net.route("1_999"))
        assertEquals(null, net.route("1_36"))
    }

    @Test fun badDataIsRejected() {
        val old = Fake.net
        assertFalse("то же самое", Routes.accept(ctx, gz(text), old))
        assertFalse("старее", Routes.accept(ctx, gz(dated("2020-01-01")), old))
        assertFalse("не gzip", Routes.accept(ctx, "404".toByteArray(), old))
        val few = JSONObject(dated("2099-01-01")).also { j ->
            val r = j.getJSONObject("routes")
            r.keys().asSequence().toList().drop(10).forEach { r.remove(it) }
        }
        assertFalse("почти пусто", Routes.accept(ctx, gz(few.toString()), old))
        assertFalse(File(ctx.filesDir, "routes.bin").exists())
    }

    /** Скачанный файл мог быть собран до появления моделей — тогда они берутся из приложения. */
    @Test fun modelsSurviveOldFormat() {
        Routes.reset(ctx)
        val old = org.json.JSONObject(text).apply { remove("fleet"); remove("metro") }
        // Порядок полей в файле важен для даты, поэтому режем текст, а не сохраняем JSON заново.
        val cut = text.substring(0, text.indexOf(",\"fleet\":")) + "}"
        assertEquals(old.length(), org.json.JSONObject(cut).length())
        File(ctx.filesDir, "routes.bin").writeBytes(gz(cut.replaceFirst(Fake.net.built, "2099-01-01")))
        val net = reload()
        assertEquals("2099-01-01", net.built)
        assertEquals(Fake.net.fleet.size, net.fleet.size)
        assertEquals(3, net.metro!!.lines.size)
    }

    @Test fun olderOrBrokenSavedFileIsIgnored() {
        for (bytes in listOf(gz(dated("2020-01-01")), "мусор".toByteArray())) {
            Routes.reset(ctx)
            File(ctx.filesDir, "routes.bin").writeBytes(bytes)
            assertEquals(Fake.net.built, reload().built)
        }
    }
}
