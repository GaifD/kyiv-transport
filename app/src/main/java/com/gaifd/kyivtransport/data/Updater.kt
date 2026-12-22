package com.gaifd.kyivtransport.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.gaifd.kyivtransport.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Новая версия на GitHub. */
class Release(val code: Int, val name: String, val notes: String, val size: Long, val sha256: String) {
    companion object {
        /** null — файл не похож на описание версии. */
        fun parse(text: String): Release? = runCatching {
            val j = JSONObject(text)
            Release(j.getInt("code"), j.getString("name"), j.optString("notes"), j.getLong("size"), j.getString("sha256").lowercase())
        }.getOrNull()?.takeIf {
            // Имя идёт в адрес файла — ничего, кроме номера, в нём быть не должно.
            it.name.matches(Regex("[0-9.]{1,20}")) && it.sha256.matches(Regex("[0-9a-f]{64}")) && it.size in 1..200_000_000
        }
    }
}

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    /** Проверили: новее ничего нет. */
    data object Latest : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Loading(val release: Release, val percent: Int) : UpdateState
    data class Ready(val release: Release, val file: File) : UpdateState
    /** release == null — не вышло проверить, иначе — скачать или открыть установку. */
    data class Failed(val release: Release?, val message: String) : UpdateState
}

/**
 * Обновление приложения из GitHub Releases: при каждой новой версии в main туда
 * выкладываются APK и update.json (см. .github/workflows/build.yml).
 * Ставит сам Android и только с тем же ключом подписи, что у установленного приложения.
 */
object Updater {
    private const val RELEASES = "https://github.com/GaifD/kyiv-transport/releases"
    private const val CHECK_EVERY_MS = 10 * 60 * 1000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state
    private var checkedAt = 0L

    internal fun show(s: UpdateState) { _state.value = s }

    private fun dir(ctx: Context) = File(ctx.cacheDir, "updates")

    /** manual — нажали «Проверить»: проверяем сразу и показываем ошибку. */
    fun check(ctx: Context, manual: Boolean) {
        when (_state.value) {
            is UpdateState.Checking, is UpdateState.Loading, is UpdateState.Ready, is UpdateState.Available -> return
            else -> {}
        }
        val now = System.currentTimeMillis()
        if (!manual && now - checkedAt in 0 until CHECK_EVERY_MS) return
        _state.value = UpdateState.Checking
        scope.launch {
            _state.value = try {
                val text = open("$RELEASES/latest/download/update.json") { it.readBytes().toString(Charsets.UTF_8) }
                checkedAt = now
                val r = text?.let { Release.parse(it) }
                when {
                    r != null && r.code > BuildConfig.VERSION_CODE -> UpdateState.Available(r)
                    text != null && r == null -> UpdateState.Failed(null, "Описание новой версии не читается")
                    else -> {
                        dir(ctx).deleteRecursively() // уже установили — скачанный APK не нужен
                        UpdateState.Latest
                    }
                }
            } catch (e: Exception) {
                UpdateState.Failed(null, reason(e))
            }
        }
    }

    /** Скачать, сверить и открыть установку. */
    fun download(ctx: Context, r: Release) {
        if (_state.value is UpdateState.Loading) return
        _state.value = UpdateState.Loading(r, 0)
        scope.launch {
            try {
                val folder = dir(ctx).apply { deleteRecursively(); mkdirs() }
                val file = File(folder, "kyiv-transport-v${r.name}.apk")
                open("$RELEASES/download/v${r.name}/${file.name}") { input ->
                    save(input, file, r) { _state.value = UpdateState.Loading(r, it) }
                } ?: throw IOException("Файл версии ${r.name} не найден")
                _state.value = UpdateState.Ready(r, file)
                install(ctx, r, file)
            } catch (e: Exception) {
                _state.value = UpdateState.Failed(r, reason(e))
            }
        }
    }

    /** Пишет поток в файл и сверяет размер и SHA-256: недокачанное или подменённое не предлагаем. */
    internal fun save(input: InputStream, file: File, r: Release, progress: (Int) -> Unit) {
        val sha = MessageDigest.getInstance("SHA-256")
        var done = 0L
        var shown = 0
        file.outputStream().use { out ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                done += n
                if (done > r.size) break
                out.write(buf, 0, n)
                sha.update(buf, 0, n)
                val p = (done * 100 / r.size).toInt()
                if (p != shown) { shown = p; progress(p) }
            }
        }
        if (done != r.size || sha.digest().joinToString("") { "%02x".format(it) } != r.sha256) {
            file.delete()
            throw IOException("Файл скачался с ошибкой, попробуйте ещё раз")
        }
    }

    fun install(ctx: Context, r: Release, file: File) {
        try {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", file)
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (e: Exception) {
            _state.value = UpdateState.Failed(r, "Не удалось открыть установку: ${e.message}")
        }
    }

    /** null — такого файла нет (404). */
    private fun <T> open(url: String, read: (InputStream) -> T): T? {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        try {
            return when (val code = conn.responseCode) {
                200 -> conn.inputStream.use(read)
                404 -> null
                else -> throw IOException("GitHub ответил $code")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun reason(e: Exception) = when (e) {
        is java.net.UnknownHostException -> "Нет интернета"
        is java.net.SocketTimeoutException -> "GitHub не отвечает"
        else -> e.message ?: e.javaClass.simpleName
    }
}
