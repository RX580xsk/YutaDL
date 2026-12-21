package com.videodl.app

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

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

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "YutaDL")
            if (responseCode != 200) {
                disconnect()
                error("HTTP $responseCode")
            }
        }

    private fun fetchLatest(): Release? {
        val json = JSONObject(open(api).inputStream.bufferedReader().use { it.readText() })
        val assets = json.getJSONArray("assets")
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (!a.getString("name").endsWith(".apk")) continue
            val digest = a.optString("digest")
            return Release(
                json.getString("tag_name").removePrefix("v"),
                a.getString("browser_download_url"),
                a.getLong("size"),
                if (digest.startsWith("sha256:")) digest.removePrefix("sha256:") else null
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
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.app_new_title, release.version))
            .setMessage(
                activity.getString(R.string.app_new_body, current, (release.size / 1_048_576).toInt())
            )
            .setPositiveButton(R.string.app_now) { _, _ -> download(release) }
            .setNegativeButton(R.string.app_later, null)
            .show()
    }

    private fun download(release: Release) {
        if (busy) return
        setBusy(true)
        val dialog = AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.app_new_title, release.version))
            .setMessage(activity.getString(R.string.app_downloading, 0))
            .setNegativeButton(R.string.btn_cancel, null)
            .setCancelable(false)
            .show()

        val job = activity.lifecycleScope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    val dir = File(activity.cacheDir, "updates").apply { mkdirs() }
                    val dest = File(dir, "YutaDL-${release.version}.apk")
                    if (dest.exists() && isValid(dest, release)) return@withContext dest
                    val part = File(dir, "update.part")
                    val conn = open(release.url)
                    try {
                        conn.inputStream.use { input ->
                            part.outputStream().use { output ->
                                val buf = ByteArray(64 * 1024)
                                var total = 0L
                                var shown = 0
                                while (true) {
                                    ensureActive()
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    output.write(buf, 0, n)
                                    total += n
                                    val pct = (total * 100 / release.size.coerceAtLeast(1)).toInt()
                                    if (pct != shown) {
                                        shown = pct
                                        activity.runOnUiThread {
                                            dialog.setMessage(activity.getString(R.string.app_downloading, pct))
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                    require(isValid(part, release)) { "arquivo corrompido" }
                    dest.delete()
                    require(part.renameTo(dest)) { "rename" }
                    dest
                }
                dialog.dismiss()
                install(apk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                dialog.dismiss()
                status.setText(R.string.app_download_failed)
                android.widget.Toast.makeText(
                    activity, R.string.app_download_failed, android.widget.Toast.LENGTH_LONG
                ).show()
            }
        }
        job.invokeOnCompletion { activity.runOnUiThread { setBusy(false) } }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            job.cancel()
            dialog.dismiss()
        }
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
