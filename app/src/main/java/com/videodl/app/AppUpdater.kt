package com.videodl.app

import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import android.net.Uri
import android.os.Build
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
    private class Release(
        val version: String, val url: String, val size: Long, val sha256: String?, val notes: String
    )

    private val api = "https://api.github.com/repos/RX580xsk/YutaDL/releases/latest"
    private val current: String =
        activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: "0"
    private var busy = false

    private val prefs = activity.getSharedPreferences("updater", 0)
    private val banner: TextView = activity.findViewById(R.id.updateBanner)
    private var lastCheck = SystemClock.elapsedRealtime()
    private var offering: Dialog? = null
    private var progressDialog: ProgressHandle? = null
    private var hidden = false
    private var readyApk: File? = null
    private var readyVersion = ""
    private var waitingPermission = false

    private companion object {
        const val MB = 1_048_576.0
        const val SNOOZE_MS = 48 * 60 * 60 * 1000L
        const val RECHECK_MS = 6 * 60 * 60 * 1000L
    }

    init {
        versionText.text = activity.getString(R.string.app_version, current)
        button.setOnClickListener { check(manual = true) }
        deleteInstalledApks()
        val pending = prefs.getString("pendingVersion", "").orEmpty()
        val file = File(activity.cacheDir, "updates/YutaDL-$pending.apk")
        if (pending.isNotEmpty() && isNewer(pending, current) && file.exists()) {
            readyApk = file
            readyVersion = pending
            showBanner(activity.getString(R.string.update_banner_ready))
        }
        banner.setOnClickListener {
            val apk = readyApk
            when {
                apk == null -> {
                    hidden = false
                    banner.visibility = View.GONE
                    progressDialog?.reopen()
                }
                // instalar fecha o app: nunca no meio do download de um vídeo
                DownloadService.busy ->
                    Toast.makeText(activity, R.string.busy_wait, Toast.LENGTH_SHORT).show()
                else -> install(apk)
            }
        }
    }

    /** Apaga APKs e pedaços de versões que este app já alcançou. */
    private fun deleteInstalledApks() {
        val name = Regex("(?:YutaDL|update)-(.+)\\.(?:apk|part)")
        File(activity.cacheDir, "updates").listFiles()?.forEach { file ->
            val version = name.matchEntire(file.name)?.groupValues?.get(1) ?: return@forEach
            if (!isNewer(version, current)) file.delete()
        }
    }

    /** manual = false: checagem silenciosa na abertura, só aparece algo se houver versão nova. */
    fun check(manual: Boolean) {
        if (busy) return
        if (!manual && offering?.isShowing == true) return
        lastCheck = SystemClock.elapsedRealtime()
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
                    // "Depois" silencia só a checagem automática; a manual mostra sempre
                    val wait = prefs.getLong("snoozeUntil", 0L) - System.currentTimeMillis()
                    // a que já está baixada fica só na faixa
                    val ready = readyApk != null && release.version == readyVersion
                    if (manual || (!ready && (wait <= 0 || wait > SNOOZE_MS))) offer(release)
                }
            }
        }
    }

    /** Ao voltar para o app, verifica de novo no máximo a cada 6 horas. */
    fun onResume() {
        if (waitingPermission) {
            // voltou da tela de permissão: se autorizou, segue para o instalador
            waitingPermission = false
            val apk = readyApk
            if (apk != null && !DownloadService.busy && activity.packageManager.canRequestPackageInstalls()) {
                install(apk)
                return
            }
        }
        if (SystemClock.elapsedRealtime() - lastCheck >= RECHECK_MS) check(manual = false)
    }

    private fun setBusy(value: Boolean) {
        busy = value
        (button as com.google.android.material.button.MaterialButton).setBusy(value, R.string.app_checking)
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
        val apks = (0 until assets.length()).map { assets.getJSONObject(it) }
            .filter { it.getString("name").endsWith(".apk") }
        // APK do processador deste aparelho; sem ele, o universal
        val suffix = when (Build.SUPPORTED_ABIS.firstOrNull()) {
            "arm64-v8a" -> "_arm64.apk"
            "armeabi-v7a" -> "_armv7.apk"
            else -> null
        }
        val a = apks.firstOrNull { suffix != null && it.getString("name").endsWith(suffix) }
            ?: apks.firstOrNull { !it.getString("name").contains("_arm") }
            ?: return null
        val digest = a.optString("digest")
        // sem SHA-256 não há como conferir o APK: não oferece
        if (!digest.startsWith("sha256:")) error("release sem sha256")
        return Release(
            json.getString("tag_name").removePrefix("v"),
            a.getString("browser_download_url"),
            a.getLong("size"),
            digest.removePrefix("sha256:"),
            json.optString("body")
        )
    }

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
        var accepted = false
        val dialog = GlassDialog.show(
            activity = activity,
            title = activity.getString(R.string.app_new_title, release.version),
            message = activity.getString(R.string.app_new_ask),
            positive = activity.getString(R.string.app_now),
            negative = activity.getString(R.string.app_later),
            iconRes = R.drawable.ic_step_download,
            prominent = true,
            meta = meta,
            extra = changelog(release.notes)
        ) {
            accepted = true
            download(release)
        }
        offering = dialog
        // "Depois", voltar ou toque fora
        dialog.setOnDismissListener {
            if (!accepted) prefs.edit().putLong("snoozeUntil", System.currentTimeMillis() + SNOOZE_MS).apply()
        }
    }

    /** Notas da release: itens com "-" e os títulos acima deles. Compacto até tocar em "Ver tudo". */
    private fun changelog(notes: String): View? {
        val lines = notes.lines().map { it.trim() }
            .filter { it.isNotEmpty() && !it.contains("http") && !it.contains("Full Changelog") }
        fun isBullet(s: String) = s.startsWith("- ") || s.startsWith("* ")
        val bullets = lines.filter(::isBullet).map { "• " + it.drop(2) }
        if (bullets.isEmpty()) return null
        val full = lines.mapIndexedNotNull { i, line ->
            when {
                isBullet(line) -> "• " + line.drop(2)
                line.startsWith("#") || lines.getOrNull(i + 1)?.let(::isBullet) == true ->
                    line.trimStart('#', ' ')
                else -> null
            }
        }.joinToString("\n")
        val short = bullets.take(2).joinToString("\n")

        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        fun label(value: CharSequence, color: Int, size: Float) = TextView(activity).apply {
            text = value
            setTextColor(color)
            textSize = size
        }
        val body = label(short, Palette.secondaryText, 14f)
        val maxHeight = (activity.resources.displayMetrics.heightPixels * 0.3f).toInt()
        val scroll = object : ScrollView(activity) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST))
            }
        }
        scroll.addView(body)
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        box.addView(label(activity.getString(R.string.update_news), Color.WHITE, 15f).apply {
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        })
        box.addView(scroll)
        if (full != short) {
            val toggle = label(activity.getString(R.string.update_see_all), Palette.primary, 14f)
            toggle.gravity = Gravity.CENTER_VERTICAL
            toggle.minHeight = dp(40)
            var open = false
            toggle.setOnClickListener {
                open = !open
                body.text = if (open) full else short
                toggle.setText(if (open) R.string.update_see_less else R.string.update_see_all)
            }
            box.addView(toggle)
        }
        return box
    }

    private fun showBanner(value: CharSequence) {
        banner.text = value
        banner.visibility = View.VISIBLE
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
        hidden = false
        readyApk = null
        banner.visibility = View.GONE
        var job: Job? = null
        var percent = 0
        val progress = GlassDialog.showProgress(
            activity = activity,
            title = activity.getString(R.string.app_downloading_title, release.version),
            iconRes = R.drawable.ic_step_download,
            cancel = activity.getString(R.string.btn_cancel),
            speedLabel = activity.getString(R.string.app_dl_speed),
            doneLabel = activity.getString(R.string.app_dl_done),
            leftLabel = activity.getString(R.string.app_dl_left),
            hide = activity.getString(R.string.update_use_app),
            onHide = {
                hidden = true
                showBanner(activity.getString(R.string.update_banner_downloading, percent))
            }
        ) {
            job?.cancel()
            banner.visibility = View.GONE
            status.setText(R.string.app_dl_paused) // o que já baixou fica guardado
        }

        progressDialog = progress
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
                                            percent = pct
                                            if (hidden) showBanner(activity.getString(R.string.update_banner_downloading, pct))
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
                // guarda antes de instalar: nada se perde se o app for fechado
                keepReady(apk, release.version)
                if (!hidden && !DownloadService.busy) {
                    install(apk)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val lost = e is IOException
                status.setText(R.string.app_download_failed)
                if (hidden) showBanner(activity.getString(R.string.update_banner_failed))
                progress.showError(
                    activity.getString(if (lost) R.string.app_dl_lost else R.string.app_download_failed),
                    activity.getString(R.string.app_dl_retry)
                ) { download(release) }
            }
        }
        job = launched
        launched.invokeOnCompletion { cause ->
            activity.runOnUiThread {
                if (cause != null) {
                    progress.dismiss() // cancelado ou tela fechada
                    banner.visibility = View.GONE
                }
                setBusy(false)
            }
        }
    }

    private fun keepReady(apk: File, version: String) {
        readyApk = apk
        readyVersion = version
        prefs.edit().putString("pendingVersion", version).apply()
        showBanner(activity.getString(R.string.update_banner_ready))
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
                waitingPermission = true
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
