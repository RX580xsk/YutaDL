package com.videodl.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.media.MediaPlayer
import android.os.Build
import android.view.Gravity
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
    private val extractUrl: (String) -> String,
    private val onPlay: (String) -> Unit,
    private val onSkip: () -> Unit
) {
    private class Result(val title: String, val meta: String, val duration: String, val bmp: Bitmap?, val photo: Boolean = false)

    private val box: android.widget.LinearLayout = activity.findViewById(R.id.previewBox)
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
    private var inlineVideo: android.widget.VideoView? = null
    private var inlineJob: Job? = null
    private var inlineFolder: java.io.File? = null
    private var playbackGeneration = 0
    private var currentBitmap: Bitmap? = null

    /** Título e miniatura da prévia na tela, se houver. */
    fun summary(): Pair<String, Bitmap?>? =
        if (box.visibility == View.VISIBLE && currentBitmap != null) titleView.text.toString() to currentBitmap else null
    @Volatile private var shownBitmap = false

    // fundo desfocado atrás da capa (preenche as laterais de vídeos verticais)
    private val backdrop = ImageView(activity).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        setColorFilter(0x66000000, PorterDuff.Mode.SRC_OVER)
        if (Build.VERSION.SDK_INT >= 31) {
            setRenderEffect(RenderEffect.createBlurEffect(18f, 18f, Shader.TileMode.CLAMP))
        }
    }

    // botão de play em vidro
    private val playButton = ImageView(activity).apply {
        val pad = (16 * density).toInt()
        setPadding(pad + (2 * density).toInt(), pad, pad - (2 * density).toInt(), pad)
        setImageResource(R.drawable.ic_player_play)
        setBackgroundResource(R.drawable.bg_player_glass)
        contentDescription = activity.getString(R.string.player_watch)
        visibility = View.GONE
    }

    // linha fina de progresso no pé da prévia enquanto o vídeo toca
    private val progressFill = View(activity).apply {
        setBackgroundColor(Palette.primary)
        pivotX = 0f
        scaleX = 0f
    }
    private val progressHolder = FrameLayout(activity).apply {
        setBackgroundColor(0x40FFFFFF)
        visibility = View.GONE
        addView(progressFill, FrameLayout.LayoutParams(-1, -1))
    }
    private val progressTick = object : Runnable {
        override fun run() {
            val v = inlineVideo ?: return
            val d = v.duration
            if (d > 0) progressFill.scaleX = (v.currentPosition.toFloat() / d).coerceIn(0f, 1f)
            if (v.isPlaying) handler.postDelayed(this, 200)
        }
    }

    private val slowPanel = android.widget.LinearLayout(activity).apply {
        orientation = android.widget.LinearLayout.VERTICAL
        visibility = View.GONE
    }
    private val slowTimer = Runnable { showSlow(R.string.preview_slow) }

    private fun slowButton(label: Int, action: () -> Unit) {
        val button = TextView(activity).apply {
            setText(label)
            setTextColor(Palette.onSurface)
            textSize = 14f
            gravity = Gravity.CENTER
            minHeight = (44 * density).toInt()
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 14 * density
                setColor(0x14FFFFFF)
                setStroke((1 * density).toInt(), 0x59FFFFFF)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        slowPanel.addView(button, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = (8 * density).toInt() })
    }

    private fun showSlow(message: Int) {
        metaView.setText(message)
        metaView.visibility = View.VISIBLE
        slowPanel.visibility = View.VISIBLE
    }

    private fun hideSlow() {
        handler.removeCallbacks(slowTimer)
        slowPanel.visibility = View.GONE
    }

    private fun dismiss() {
        job?.cancel()
        hideSlow()
        box.visibility = View.GONE
    }

    init {
        box.addView(slowPanel, android.widget.LinearLayout.LayoutParams(-1, -2))
        slowButton(R.string.preview_retry) { fetch(lastUrl) }
        slowButton(R.string.btn_cancel) { dismiss() }
        slowButton(R.string.preview_skip) { dismiss(); onSkip() }
        val size = (60 * density).toInt()
        image.scaleType = ImageView.ScaleType.FIT_CENTER   // capa inteira, sem ampliar/cortar
        image.setBackgroundColor(Color.TRANSPARENT)
        frame.addView(backdrop, 0, FrameLayout.LayoutParams(-1, -1))
        frame.addView(playButton, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        frame.addView(progressHolder, FrameLayout.LayoutParams(-1, (3 * density).toInt(), Gravity.BOTTOM))
        frame.setOnClickListener {
            if (lastUrl.startsWith("http")) {
                val video = inlineVideo
                if (video == null) {
                    if (playButton.visibility == View.VISIBLE) playInline(lastUrl)
                } else if (video.isPlaying) {
                    video.pause()
                    playButton.visibility = View.VISIBLE
                } else {
                    video.start()
                    playButton.visibility = View.GONE
                    handler.post(progressTick)
                }
            }
        }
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
            stopInline()
            job?.cancel()
            hideSlow()
            lastUrl = ""
            box.visibility = View.GONE
            return
        }
        if (url == lastUrl) return
        stopInline()
        lastUrl = url
        currentBitmap = null
        shownBitmap = false
        image.setImageDrawable(null)
        fetch(url)
    }

    private fun fetch(url: String) {
        job?.cancel()
        hideSlow()
        val cached = cache.get(url)
        if (cached != null) {
            show(cached)
            return
        }
        showLoading()
        handler.postDelayed(slowTimer, 12_000)
        job = activity.lifecycleScope.launch {
            var fullDone = false
            var shownAny = false
            var fast: Result? = null

            // caminho rápido (YouTube / TikTok): aparece em ~0,3 s
            launch {
                val r = withContext(Dispatchers.IO) { fastPath(url) }
                if (r != null && url == lastUrl && !fullDone) {
                    shownAny = true
                    fast = r
                    show(r)
                }
            }

            // yt-dlp: serve para qualquer site e completa a duração
            if (!ready) return@launch   // engineReady() chama de novo
            val full = withContext(Dispatchers.IO) { slowPath(url) { shownBitmap } }
            fullDone = true
            if (url != lastUrl) return@launch
            if (full != null) {
                // o que já apareceu na tela não muda; o yt-dlp só completa o que faltou
                val placeholders = listOf(
                    activity.getString(R.string.preview_default_video),
                    activity.getString(R.string.preview_default_tiktok)
                )
                val title = fast?.title?.takeIf { it.isNotBlank() && it !in placeholders } ?: full.title
                val meta = fast?.meta?.takeIf { it.isNotBlank() } ?: full.meta
                val complete = Result(title, meta, full.duration.ifBlank { fast?.duration.orEmpty() }, full.bmp ?: currentBitmap, full.photo)
                cache.put(url, complete)
                show(complete)
            } else if (!shownAny) {
                handler.removeCallbacks(slowTimer)
                loading.visibility = View.GONE
                titleView.setText(R.string.preview_failed)
                showSlow(R.string.preview_failed_hint)
            }
        }
    }

    // ---------- interface ----------

    private fun showLoading() {
        playButton.visibility = View.GONE
        box.visibility = View.VISIBLE
        frame.visibility = View.VISIBLE
        image.setImageDrawable(null)
        image.alpha = 1f
        backdrop.setImageDrawable(null)
        progressHolder.visibility = View.GONE
        currentBitmap = null
        shownBitmap = false
        badge.visibility = View.GONE
        titleView.setText(R.string.preview_loading)
        metaView.visibility = View.GONE
        loading.visibility = View.VISIBLE
        setFrameHeight((190 * density).toInt())
    }

    private fun show(r: Result) {
        hideSlow()
        playButton.visibility = if (r.photo) View.GONE else View.VISIBLE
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
                currentBitmap = bmp
                // altura acompanha o formato da imagem (vídeo vertical aparece inteiro)
                val fw = if (frame.width > 0) frame.width
                else activity.resources.displayMetrics.widthPixels - (84 * density).toInt()
                val h = (fw.toFloat() * bmp.height / bmp.width)
                    .coerceIn(120f * density, 220f * density).toInt()
                setFrameHeight(h)
                // fundo: cópia minúscula da capa, esticada e desfocada
                val tw = 64
                val th = (tw * bmp.height / bmp.width).coerceAtLeast(2)
                backdrop.setImageBitmap(Bitmap.createScaledBitmap(bmp, tw, th, true))
                // capa nítida, inteira e centralizada; cantos redondos se houver faixas nas laterais
                val shownW = minOf(fw.toFloat(), h.toFloat() * bmp.width / bmp.height)
                val letterboxed = shownW < fw - 2 * density
                image.setImageBitmap(
                    if (letterboxed) roundCorners(bmp, 14f * density * bmp.width / shownW) else bmp
                )
            }
            shownBitmap = true
        } else if (currentBitmap == null) {
            loading.visibility = View.GONE
            image.setImageDrawable(null)
            frame.visibility = View.VISIBLE
        }
    }

    private fun stopInline() {
        playbackGeneration++
        inlineJob?.cancel()
        inlineVideo?.let {
            it.stopPlayback()
            frame.removeView(it)
        }
        inlineVideo = null
        handler.removeCallbacks(progressTick)
        progressHolder.visibility = View.GONE
        progressFill.scaleX = 0f
        image.animate().cancel()
        image.alpha = 1f
        // A download in progress owns its temporary folder until it finishes.
        inlineFolder?.let { folder ->
            if (inlineJob?.isActive != true) folder.deleteRecursively()
        }
        inlineFolder = null
        loading.visibility = View.GONE
    }

    private fun playInline(url: String) {
        val generation = ++playbackGeneration
        val folder = java.io.File(activity.cacheDir, "inline-" + java.util.UUID.randomUUID())
        inlineFolder = folder
        playButton.visibility = View.GONE
        loading.visibility = View.VISIBLE
        inlineJob = activity.lifecycleScope.launch {
            // The downloader is blocking. Clean up even if the link changes while it runs.
            val file = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                runCatching {
                    folder.mkdirs()
                    val request = YoutubeDLRequest(url).apply {
                        addOption("--no-playlist")
                        addOption("-f", "b[height<=480][ext=mp4]/b[ext=mp4]/b")
                        addOption("-o", java.io.File(folder, "preview.%(ext)s").absolutePath)
                    }
                    YoutubeDL.getInstance().execute(request, java.util.UUID.randomUUID().toString()) { _, _, _ -> }
                    folder.listFiles()?.firstOrNull { it.isFile && !it.name.endsWith(".part") }
                        ?: error("Preview unavailable")
                }.getOrNull()
            }
            if (generation != playbackGeneration || file == null) {
                folder.deleteRecursively()
                if (generation == playbackGeneration) {
                    loading.visibility = View.GONE
                    playButton.visibility = View.VISIBLE
                    android.widget.Toast.makeText(activity, R.string.player_error, android.widget.Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            val video = android.widget.VideoView(activity)
            inlineVideo = video
            frame.addView(video, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
            // Keep the small playback button and loading indicator above the video.
            playButton.bringToFront()
            loading.bringToFront()
            badge.bringToFront()
            progressHolder.bringToFront()
            video.setOnTouchListener { _, event ->
                if (event.action == android.view.MotionEvent.ACTION_UP) frame.performClick()
                true
            }
            video.setOnPreparedListener { mp ->
                loading.visibility = View.GONE
                // a prévia assume a proporção real do vídeo (vertical, quadrado ou horizontal)
                if (mp.videoWidth > 0 && mp.videoHeight > 0) {
                    val fw = if (frame.width > 0) frame.width
                    else activity.resources.displayMetrics.widthPixels - (84 * density).toInt()
                    setFrameHeight(
                        (fw.toFloat() * mp.videoHeight / mp.videoWidth)
                            .coerceIn(120f * density, 220f * density).toInt()
                    )
                }
                video.start()
                progressHolder.visibility = View.VISIBLE
                handler.post(progressTick)
            }
            // quando o primeiro quadro aparece, a capa some suavemente
            video.setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    image.animate().alpha(0f).setDuration(220).start()
                }
                false
            }
            video.setOnCompletionListener {
                video.seekTo(0)
                progressFill.scaleX = 0f
                image.animate().alpha(1f).setDuration(160).start()
                playButton.visibility = View.VISIBLE
            }
            video.setOnErrorListener { _, _, _ ->
                stopInline()
                playButton.visibility = View.VISIBLE
                android.widget.Toast.makeText(activity, R.string.player_error, android.widget.Toast.LENGTH_SHORT).show()
                true
            }
            video.setVideoPath(file.absolutePath)
        }
    }

    private fun roundCorners(src: Bitmap, radius: Float): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        Canvas(out).drawRoundRect(RectF(0f, 0f, src.width.toFloat(), src.height.toFloat()), radius, radius, paint)
        return out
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
        val instagram = url.contains("instagram.com", true) || url.contains("instagr.am", true)
        val info = YoutubeDL.getInstance().getInfo(
            YoutubeDLRequest(url).apply {
                if (instagram) addOption("--ignore-no-formats-error")
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--socket-timeout", "8")
                addOption("--extractor-args", "youtube:skip=hls,dash,translated_subs")
            }
        )
        val bmp = if (haveImage()) null
        else info.thumbnail?.let { t -> httpGet(t)?.let { decode(it) } }
        Result(info.title ?: activity.getString(R.string.preview_default_video), info.uploader ?: "", formatDuration(info.duration.toLong()), bmp,
            instagram && info.formats.isNullOrEmpty())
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
