package com.videodl.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.LruCache
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Prévia do vídeo (miniatura, título, autor, duração) assim que o link é colado.
 *
 * Velocidade:
 *  - colar dispara a busca na hora; digitar espera só 0,4 s
 *  - caminho rápido em paralelo com o yt-dlp: YouTube e TikTok têm endpoints
 *    leves (oEmbed / miniatura direta) que respondem em ~0,3 s
 *  - o yt-dlp continua rodando e completa a duração; se o caminho rápido já
 *    mostrou a imagem, ele não baixa a miniatura de novo
 *  - o yt-dlp da prévia pula manifestos HLS/DASH (não precisa deles)
 *  - cache em memória: colar o mesmo link de novo é instantâneo
 */
class PreviewController(
    private val activity: AppCompatActivity,
    private val input: EditText,
    private val extractUrl: (String) -> String
) {
    private class Result(val title: String, val meta: String, val duration: String, val bmp: Bitmap?)

    private val box: View = activity.findViewById(R.id.previewBox)
    private val frame: FrameLayout = activity.findViewById(R.id.previewFrame)
    private val image: ImageView = activity.findViewById(R.id.previewImage)
    private val loading: ProgressBar = activity.findViewById(R.id.previewLoading)
    private val badge: TextView = activity.findViewById(R.id.previewDuration)
    private val titleView: TextView = activity.findViewById(R.id.previewTitle)
    private val metaView: TextView = activity.findViewById(R.id.previewMeta)

    private val handler = Handler(Looper.getMainLooper())
    private val debounce = Runnable { load(extractUrl(input.text.toString())) }
    private val density = activity.resources.displayMetrics.density
    private var ready = false
    private var job: Job? = null
    private var lastUrl = ""
    private var currentBitmap: Bitmap? = null
    @Volatile private var shownBitmap = false

    init {
        val radius = 16f * density
        frame.clipToOutline = true
        frame.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun afterTextChanged(s: Editable?) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                handler.removeCallbacks(debounce)
                // colar (muitos caracteres de uma vez) busca na hora; digitar espera um pouco
                if (count - before > 8) handler.post(debounce) else handler.postDelayed(debounce, 400)
            }
        })
    }

    /** Chamado quando o yt-dlp terminou de iniciar. */
    fun engineReady() {
        ready = true
        val url = extractUrl(input.text.toString())
        if (url.startsWith("http")) {
            lastUrl = ""
            load(url)
        }
    }

    private fun load(url: String) {
        if (!url.startsWith("http")) {
            job?.cancel()
            lastUrl = ""
            box.visibility = View.GONE
            return
        }
        if (url == lastUrl) return
        lastUrl = url
        fetch(url)
    }

    private fun fetch(url: String) {
        job?.cancel()
        val cached = cache.get(url)
        if (cached != null) {
            show(cached)
            return
        }
        showLoading()
        job = activity.lifecycleScope.launch {
            var fullDone = false
            var shownAny = false

            // caminho rápido (YouTube / TikTok): aparece em ~0,3 s
            launch {
                val r = withContext(Dispatchers.IO) { fastPath(url) }
                if (r != null && url == lastUrl && !fullDone) {
                    shownAny = true
                    show(r)
                }
            }

            // yt-dlp: serve para qualquer site e completa a duração
            if (!ready) return@launch   // engineReady() chama de novo
            val full = withContext(Dispatchers.IO) { slowPath(url) { shownBitmap } }
            fullDone = true
            if (url != lastUrl) return@launch
            if (full != null) {
                val complete = Result(full.title, full.meta, full.duration, full.bmp ?: currentBitmap)
                cache.put(url, complete)
                show(complete)
            } else if (!shownAny) {
                box.visibility = View.GONE
            }
        }
    }

    // ---------- interface ----------

    private fun showLoading() {
        box.visibility = View.VISIBLE
        frame.visibility = View.VISIBLE
        image.setImageDrawable(null)
        currentBitmap = null
        shownBitmap = false
        badge.visibility = View.GONE
        titleView.setText(R.string.preview_loading)
        metaView.visibility = View.GONE
        loading.visibility = View.VISIBLE
        setFrameHeight((190 * density).toInt())
    }

    private fun show(r: Result) {
        box.visibility = View.VISIBLE
        titleView.text = r.title
        metaView.text = r.meta
        metaView.visibility = if (r.meta.isBlank()) View.GONE else View.VISIBLE
        badge.text = r.duration
        badge.visibility = if (r.duration.isBlank()) View.GONE else View.VISIBLE

        val bmp = r.bmp
        if (bmp != null) {
            loading.visibility = View.GONE
            frame.visibility = View.VISIBLE
            if (bmp !== currentBitmap) {
                image.setImageBitmap(bmp)
                currentBitmap = bmp
                // altura acompanha o formato da imagem (vídeo vertical aparece inteiro)
                val fw = if (frame.width > 0) frame.width
                else activity.resources.displayMetrics.widthPixels - (84 * density).toInt()
                val h = (fw.toFloat() * bmp.height / bmp.width)
                    .coerceIn(120f * density, 320f * density).toInt()
                setFrameHeight(h)
            }
            shownBitmap = true
        } else if (currentBitmap == null) {
            loading.visibility = View.GONE
            image.setImageDrawable(null)
            frame.visibility = View.GONE
        }
    }

    private fun setFrameHeight(h: Int) {
        val lp = frame.layoutParams
        if (lp.height != h) {
            lp.height = h
            frame.layoutParams = lp
        }
    }

    // ---------- busca ----------

    private suspend fun fastPath(url: String): Result? {
        val host = try { URL(url).host.lowercase() } catch (e: Exception) { return null }
        return when {
            host.contains("youtube.com") || host.contains("youtu.be") -> fastYoutube(url)
            host.contains("tiktok.com") -> fastTiktok(url)
            else -> null
        }
    }

    private suspend fun fastYoutube(url: String): Result? = coroutineScope {
        val id = YT_ID.find(url)?.groupValues?.get(1) ?: return@coroutineScope null
        val meta = async(Dispatchers.IO) {
            httpGet("https://www.youtube.com/oembed?format=json&url=" + URLEncoder.encode(url, "UTF-8"))
                ?.let { runCatching { JSONObject(String(it, Charsets.UTF_8)) }.getOrNull() }
        }
        val thumb = async(Dispatchers.IO) {
            listOf("maxresdefault", "hqdefault").firstNotNullOfOrNull { n ->
                httpGet("https://i.ytimg.com/vi/$id/$n.jpg")?.let { decode(it) }
            }
        }
        val o = meta.await()
        val bmp = thumb.await()
        if (o == null && bmp == null) null
        else Result(o?.optString("title").orEmpty().ifBlank { activity.getString(R.string.preview_default_video) }, o?.optString("author_name").orEmpty(), "", bmp)
    }

    private suspend fun fastTiktok(url: String): Result? = coroutineScope {
        val oembed = async(Dispatchers.IO) {
            httpGet("https://www.tiktok.com/oembed?url=" + URLEncoder.encode(url, "UTF-8"))
                ?.let { runCatching { JSONObject(String(it, Charsets.UTF_8)) }.getOrNull() }
        }
        val tikwm = async(Dispatchers.IO) { TikwmClient.fetch(url) }
        val o = oembed.await()
        val t = tikwm.await()
        if (o == null && t == null) return@coroutineScope null

        val candidates = listOfNotNull(
            o?.optString("thumbnail_url")?.takeIf { it.isNotBlank() },
            t?.cover?.takeIf { it.isNotBlank() }
        )
        val bmp = candidates.firstNotNullOfOrNull { u -> httpGet(u)?.let { decode(it) } }
        val title = (o?.optString("title").orEmpty().ifBlank { t?.title.orEmpty() }).ifBlank { activity.getString(R.string.preview_default_tiktok) }
        val author = o?.optString("author_name").orEmpty().ifBlank { t?.author.orEmpty() }
        Result(title, author, formatDuration(t?.durationSec ?: 0L), bmp)
    }

    private fun slowPath(url: String, haveImage: () -> Boolean): Result? = try {
        val info = YoutubeDL.getInstance().getInfo(
            YoutubeDLRequest(url).apply {
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--socket-timeout", "8")
                addOption("--extractor-args", "youtube:skip=hls,dash,translated_subs")
            }
        )
        val bmp = if (haveImage()) null
        else info.thumbnail?.let { t -> httpGet(t)?.let { decode(it) } }
        Result(info.title ?: activity.getString(R.string.preview_default_video), info.uploader ?: "", formatDuration(info.duration.toLong()), bmp)
    } catch (e: Exception) {
        null
    }

    private fun httpGet(raw: String): ByteArray? = try {
        val c = URL(raw.replaceFirst("http://", "https://")).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 6000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", UA)
        if (raw.contains("tiktok", ignoreCase = true)) c.setRequestProperty("Referer", "https://www.tiktok.com/")
        if (c.responseCode != 200) {
            c.disconnect()
            null
        } else {
            val data = c.inputStream.use { it.readBytes() }
            c.disconnect()
            data
        }
    } catch (e: Exception) {
        null
    }

    private fun decode(bytes: ByteArray): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 800) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (e: Exception) {
        null
    }

    private fun formatDuration(sec: Long): String {
        if (sec <= 0) return ""
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    private companion object {
        const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
        val YT_ID = Regex("(?:v=|youtu\\.be/|shorts/|embed/|live/)([A-Za-z0-9_-]{11})")

        // cache de até ~12 MB (sobrevive à recriação da tela)
        val cache = object : LruCache<String, Result>(12 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Result): Int = (value.bmp?.byteCount ?: 0) + 1024
        }
    }
}
