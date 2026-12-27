package com.videodl.app

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale

/** Atualização do próprio app a partir da última release do GitHub. */
class AppUpdater(
    private val activity: AppCompatActivity,
    versionText: TextView,
    private val button: Button,
    private val status: TextView
) {
    private class Release(val version: String, val url: String, val size: Long, val sha256: String?)

    private val api = "https://api.github.com/repos/RX580xsk/YutaDL/releases/latest"
    private val current: String =
        activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: "0"
    private var busy = false

    private companion object {
        const val MB = 1_048_576.0
    }

    init {
        versionText.text = activity.getString(R.string.app_version, current)
        button.setOnClickListener { check(manual = true) }
    }

    /** manual = false: checagem silenciosa na abertura, só aparece algo se houver versão nova. */
    fun check(manual: Boolean) {
        if (busy) return
        setBusy(true)
        if (manual) status.setText(R.string.app_checking)
        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { fetchLatest() } }
            setBusy(false)
            val release = result.getOrNull()
            when {
                result.isFailure -> if (manual) status.setText(R.string.app_check_failed)
                release == null || !isNewer(release.version, current) -> {
                    File(activity.cacheDir, "updates").deleteRecursively() // APK já instalado
                    if (manual) status.setText(R.string.app_up_to_date)
                }
                else -> {
                    status.text = ""
                    offer(release)
                }
            }
        }
    }

    private fun setBusy(value: Boolean) {
        busy = value
        button.isEnabled = !value
    }

    private fun open(url: String, from: Long = 0L): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "YutaDL")
            if (from > 0) setRequestProperty("Range", "bytes=$from-")
            val code = responseCode
            if (code != 200 && code != 206) {
                disconnect()
                error("HTTP $code")
            }
        }

    private fun fetchLatest(): Release? {
        val json = JSONObject(open(api).inputStream.bufferedReader().use { it.readText() })
        val assets = json.getJSONArray("assets")
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (!a.getString("name").endsWith(".apk")) continue
            val digest = a.optString("digest")
            // sem SHA-256 não há como conferir o APK: não oferece
            if (!digest.startsWith("sha256:")) error("release sem sha256")
            return Release(
                json.getString("tag_name").removePrefix("v"),
                a.getString("browser_download_url"),
                a.getLong("size"),
                digest.removePrefix("sha256:")
            )
        }
        return null
    }

    // compara número por número: 1.10 é mais novo que 1.9
    private fun isNewer(remote: String, local: String): Boolean {
        fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val r = parts(remote)
        val l = parts(local)
        for (i in 0 until maxOf(r.size, l.size)) {
            val diff = r.getOrElse(i) { 0 } - l.getOrElse(i) { 0 }
            if (diff != 0) return diff > 0
        }
        return false
    }

    private fun offer(release: Release) {
        if (activity.isFinishing || activity.isDestroyed) return
        // 1.1 → 1.4  •  67 MB  •  Dados móveis (este último só se a rede for tarifada)
        val meta = buildString {
            append("$current → ${release.version}")
            append("  •  ${(release.size / MB).toInt()} MB")
            if (isMetered()) append("  •  ${activity.getString(R.string.app_meta_metered)}")
        }
        GlassDialog.show(
            activity = activity,
            title = activity.getString(R.string.app_new_title, release.version),
            message = activity.getString(R.string.app_new_ask),
            positive = activity.getString(R.string.app_now),
            negative = activity.getString(R.string.app_later),
            iconRes = R.drawable.ic_step_download,
            prominent = true,
            meta = meta
        ) { download(release) }
    }

    private fun isMetered(): Boolean = try {
        val cm = activity.getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
            as android.net.ConnectivityManager
        cm.isActiveNetworkMetered
    } catch (e: Exception) {
        false // sem a permissão de estado da rede: simplesmente não mostra o aviso
    }

    private fun download(release: Release) {
        if (busy) return
        setBusy(true)
        var job: Job? = null
        val progress = GlassDialog.showProgress(
            activity = activity,
            title = activity.getString(R.string.app_downloading_title, release.version),
            iconRes = R.drawable.ic_step_download,
            cancel = activity.getString(R.string.btn_cancel),
            speedLabel = activity.getString(R.string.app_dl_speed),
            doneLabel = activity.getString(R.string.app_dl_done),
            leftLabel = activity.getString(R.string.app_dl_left)
        ) {
            job?.cancel()
            status.setText(R.string.app_dl_paused) // o que já baixou fica guardado
        }

        val launched = activity.lifecycleScope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    val dir = File(activity.cacheDir, "updates").apply { mkdirs() }
                    val dest = File(dir, "YutaDL-${release.version}.apk")
                    if (dest.exists() && isValid(dest, release)) return@withContext dest
                    val part = File(dir, "update-${release.version}.part")
                    val sizeMb = (release.size / MB).toInt()

                    // continua de onde parou, se houver um pedaço baixado desta versão
                    val resumeFrom = if (part.exists() && part.length() in 1 until release.size) part.length() else 0L
                    val conn = open(release.url, resumeFrom)
                    val resumed = resumeFrom > 0 && conn.responseCode == 206
                    try {
                        conn.inputStream.use { input ->
                            FileOutputStream(part, resumed).use { output ->
                                val buf = ByteArray(64 * 1024)
                                var total = if (resumed) resumeFrom else 0L
                                var lastTick = System.nanoTime()
                                var lastBytes = total
                                var speed = 0.0 // bytes por segundo, média suavizada
                                if (resumed) {
                                    val startBytes = total
                                    val startPct = (startBytes * 100 / release.size.coerceAtLeast(1)).toInt()
                                    activity.runOnUiThread {
                                        progress.update(startPct, "–", activity.getString(R.string.app_dl_progress, (startBytes / MB).toInt(), sizeMb), "–")
                                    }
                                }
                                while (true) {
                                    ensureActive()
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    output.write(buf, 0, n)
                                    total += n
                                    val now = System.nanoTime()
                                    val dt = (now - lastTick) / 1e9
                                    if (dt >= 0.4) {
                                        val instant = (total - lastBytes) / dt
                                        speed = if (speed == 0.0) instant else speed * 0.7 + instant * 0.3
                                        lastTick = now
                                        lastBytes = total
                                        val done = total
                                        val bps = speed
                                        val pct = (done * 100 / release.size.coerceAtLeast(1)).toInt()
                                        val left = if (bps > 1.0) ((release.size - done) / bps).toLong() else -1L
                                        activity.runOnUiThread {
                                            progress.update(
                                                pct,
                                                speedText(bps),
                                                activity.getString(R.string.app_dl_progress, (done / MB).toInt(), sizeMb),
                                                etaText(left)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                    // chegou em 100%: avisa que está conferindo o arquivo, para não parecer travado
                    activity.runOnUiThread {
                        progress.update(100, "–", activity.getString(R.string.app_dl_progress, sizeMb, sizeMb), "–")
                        progress.setStatus(activity.getString(R.string.app_dl_verifying))
                    }
                    if (!isValid(part, release)) {
                        part.delete() // pedaço ruim: a próxima tentativa começa do zero
                        error("arquivo corrompido")
                    }
                    dest.delete()
                    require(part.renameTo(dest)) { "rename" }
                    dest
                }
                progress.setStatus(activity.getString(R.string.app_dl_ready))
                delay(600)
                progress.dismiss()
                install(apk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val lost = e is IOException
                status.setText(R.string.app_download_failed)
                progress.showError(
                    activity.getString(if (lost) R.string.app_dl_lost else R.string.app_download_failed),
                    activity.getString(R.string.app_dl_retry)
                ) { download(release) }
            }
        }
        job = launched
        launched.invokeOnCompletion { cause ->
            activity.runOnUiThread {
                if (cause != null) progress.dismiss() // cancelado ou tela fechada
                setBusy(false)
            }
        }
    }

    private fun speedText(bytesPerSecond: Double): String =
        if (bytesPerSecond >= MB) {
            String.format(Locale.getDefault(), "%.1f MB/s", bytesPerSecond / MB)
        } else {
            String.format(Locale.getDefault(), "%d KB/s", (bytesPerSecond / 1024).toInt())
        }

    private fun etaText(seconds: Long): String = when {
        seconds < 0 -> "–"
        seconds < 90 -> activity.getString(R.string.app_dl_eta_s, maxOf(1L, seconds).toInt())
        else -> activity.getString(R.string.app_dl_eta_min, ((seconds + 59) / 60).toInt())
    }

    private fun isValid(file: File, release: Release): Boolean {
        if (file.length() != release.size) return false
        val expected = release.sha256 ?: return true
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }.equals(expected, ignoreCase = true)
    }

    private fun install(apk: File) {
        try {
            if (!activity.packageManager.canRequestPackageInstalls()) {
                status.setText(R.string.app_allow_install)
                android.widget.Toast.makeText(
                    activity, R.string.app_allow_install, android.widget.Toast.LENGTH_LONG
                ).show()
                activity.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${activity.packageName}")
                    )
                )
                return
            }
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.updates", apk)
            activity.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        } catch (e: Exception) {
            status.setText(R.string.app_download_failed)
        }
    }
}
