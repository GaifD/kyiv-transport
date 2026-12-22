package com.gaifd.kyivtransport

import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import com.gaifd.kyivtransport.data.Release
import com.gaifd.kyivtransport.data.Updater
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdaterTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val apk = ByteArray(200_000) { (it * 31).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
    private fun release(size: Long = apk.size.toLong(), sha256: String = sha) = Release(9, "2.0.0", "", size, sha256)
    private fun file() = File(ctx.cacheDir, "updates/a.apk").apply { parentFile!!.mkdirs() }

    @Test fun parsesDescription() {
        fun json(name: String) = """{"code":9,"name":"$name","notes":"- Раз","size":5,"sha256":"$sha"}"""
        assertEquals(9, Release.parse(json("2.0.0"))!!.code)
        assertNull("чужой путь в имени", Release.parse(json("../../x")))
        assertNull(Release.parse("<html>"))
        assertNull(Release.parse("{}"))
    }

    @Test fun savesOnlyExactFile() {
        val f = file()
        var last = 0
        Updater.save(apk.inputStream(), f, release()) { last = it }
        assertArrayEquals(apk, f.readBytes())
        assertEquals(100, last)
        for (bad in listOf(release(sha256 = "0".repeat(64)), release(size = 100), release(size = 300_000))) {
            assertThrows(IOException::class.java) { Updater.save(apk.inputStream(), f, bad) {} }
            assertFalse(f.exists())
        }
    }

    @Test fun opensInstaller() {
        val f = file().apply { writeBytes(apk) }
        assertNotNull(FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", f))
        Updater.install(ctx, release(), f)
        val i = shadowOf(ctx).nextStartedActivity
        assertEquals("application/vnd.android.package-archive", i.type)
        assertEquals("content", i.data!!.scheme)
    }
}
