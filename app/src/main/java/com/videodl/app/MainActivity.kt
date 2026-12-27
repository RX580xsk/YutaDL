package com.videodl.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.core.content.ContextCompat
import android.widget.ImageButton
import android.text.TextWatcher
import android.text.Editable
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.webkit.MimeTypeMap
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.lifecycle.lifecycleScope
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : AppCompatActivity() {

    private data class HItem(val name: String, val uri: String, val mime: String, val src: String = "")

    private lateinit var content: BackdropFrame
    private lateinit var aurora: AuroraDrawable
    private val glassCards = mutableListOf<GlassSurface>()
    private lateinit var nav: GlassNavBar
    private lateinit var scene: BackdropFrame
    private lateinit var lens: GlassLens
    private lateinit var preview: PreviewController
    private var tabW = 0
    private var lensW = 0
    private lateinit var tabs: List<ViewGroup>
    private lateinit var pages: List<View>

    private lateinit var urlInput: EditText
    private lateinit var btn: Button
    private lateinit var progress: ProgressBar
    private lateinit var status: TextView
    private lateinit var pasteBtn: ImageButton
    private lateinit var platformBadge: TextView
    private lateinit var formatPill: TextView
    private lateinit var howCard: View
    private lateinit var howTitle: View
    private lateinit var howSub: View
    private lateinit var howSteps: View
    private lateinit var howChevron: View
    private lateinit var howCollapsed: View
    private var howOpen = true
    private lateinit var historyList: LinearLayout
    private lateinit var historyEmpty: TextView
    private lateinit var versionText: TextView
    private lateinit var updateBtn: Button
    private lateinit var settingsStatus: TextView

    private val prefs by lazy { getSharedPreferences("videodl", MODE_PRIVATE) }
    private var historyItems: List<HItem> = emptyList()
    private var current = 0
    private var ready = false
    private var downloading = false

    private var fmtOnce: Int? = null          // formato só para o vídeo atual
    private var lastSeenUrl = ""
    private var showingResult = false
    private var lastSaved: List<Pair<String, String>> = emptyList()   // uri, mime
    private var historyQuery = ""
    // miniaturas guardadas em memória: a busca não precisa ler tudo de novo (até 1/16 da RAM do app)
    private val thumbCache = object : android.util.LruCache<String, android.graphics.Bitmap>(
        (Runtime.getRuntime().maxMemory() / 16).toInt()
    ) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap) = value.byteCount
    }
    private class Meta(val size: Long, val added: Long, val durationMs: Long)
    private val metaCache = java.util.concurrent.ConcurrentHashMap<String, Meta>()
    private lateinit var linkHint: TextView
    private lateinit var resultActions: View

    private val accent = Color.parseColor("#8FD3DC")
    private val tabOff = Color.parseColor("#C5CDCF")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        content = findViewById(R.id.content)
        aurora = AuroraDrawable(this)
        content.background = aurora
        collectGlass(content)
        glassCards.forEach { it.host = content; it.backdrop = aurora }
        content.onBackgroundChanged = { glassCards.forEach { it.invalidate() } }
        nav = findViewById(R.id.nav)
        scene = findViewById(R.id.scene)
        lens = findViewById(R.id.lens)
        pages = listOf(
            findViewById(R.id.pageHome), findViewById(R.id.pageHistory), findViewById(R.id.pageSettings)
        )
        // Início, Histórico, Ajustes (o Formato virou um botão no card da tela Início)
        tabs = listOf(R.id.tab0, R.id.tab1, R.id.tab3).map { findViewById<ViewGroup>(it) }

        urlInput = findViewById(R.id.urlInput)
        btn = findViewById(R.id.downloadBtn)
        progress = findViewById(R.id.progress)
        status = findViewById(R.id.status)
        status.setOnClickListener { showDetails() }
        pasteBtn = findViewById(R.id.pasteBtn)
        platformBadge = findViewById(R.id.platformBadge)
        formatPill = findViewById(R.id.formatPill)
        howCard = findViewById(R.id.howCard)
        howTitle = findViewById(R.id.howTitle)
        howSub = findViewById(R.id.howSub)
        howSteps = findViewById(R.id.howSteps)
        howChevron = findViewById(R.id.howChevron)
        howCollapsed = findViewById(R.id.howCollapsed)
        historyList = findViewById(R.id.historyList)
        historyEmpty = findViewById(R.id.historyEmpty)
        versionText = findViewById(R.id.versionText)
        updateBtn = findViewById(R.id.updateBtn)
        settingsStatus = findViewById(R.id.settingsStatus)

        onBackPressedDispatcher.addCallback(this, tutorialBack)
        onBackPressedDispatcher.addCallback(this, selectionBack)
        linkHint = findViewById(R.id.linkHint)
        resultActions = findViewById(R.id.resultActions)
        setupResultActions()
        setupInsets()
        setupNav()
        setupHome()
        preview = PreviewController(this, urlInput, { extractUrl(it) }, { VideoPlayer(this).openPreview(it) }, onSkip = { btn.performClick() })
        setupHistory()
        setupFormat()
        updateBtn.setOnClickListener { updateEngine(true) }
        appUpdater = AppUpdater(
            this, findViewById(R.id.appVersionText), findViewById(R.id.appUpdateBtn),
            findViewById(R.id.appUpdateStatus)
        )
        findViewById<View>(R.id.deleteAllRow).apply {
            pressFeedback(this)
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                confirmDeleteAll()
            }
        }
        findViewById<View>(R.id.contactTelegram).apply {
            pressFeedback(this)
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                // abre direto no app do Telegram; se não tiver, cai no link web
                openLink("tg://resolve?domain=RX580xsk", "https://t.me/RX580xsk")
            }
        }
        findViewById<View>(R.id.contactGithub).apply {
            pressFeedback(this)
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                openLink("https://github.com/RX580xsk")
            }
        }

        findViewById<View>(R.id.replayTutorial).apply {
            pressFeedback(this)
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                showTutorial()
            }
        }

        handleShare(intent)
        initEngine()
        if (!prefs.getBoolean("tutorialDone", false)) showTutorial()
        else if (savedInstanceState == null) appUpdater.check(manual = false)
        followDownload()
    }

    // ---------- tutorial de primeira abertura ----------

    private var tutorial: TutorialOverlay? = null
    private lateinit var appUpdater: AppUpdater
    private val tutorialBack = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { tutorial?.back() }
    }

    private fun showTutorial() {
        if (tutorial != null) return
        // fecha o teclado e tira o foco do campo de link
        currentFocus?.let {
            it.clearFocus()
            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .hideSoftInputFromWindow(it.windowToken, 0)
        }
        val art = TutorialArt(this)
        val steps = listOf(
            TutorialStep(art::welcome, getString(R.string.tut_welcome_title),
                getString(R.string.tut_welcome_body), 0),
            TutorialStep(art::link, getString(R.string.tut_share_title),
                getString(R.string.tut_share_body), 0),
            TutorialStep(art::format, getString(R.string.tut_format_title),
                getString(R.string.tut_format_body), 0),
            TutorialStep(art::notification, getString(R.string.tut_update_title),
                getString(R.string.tut_update_body), 0),
            TutorialStep(art::history, getString(R.string.tut_history_title),
                getString(R.string.tut_history_body), 1)
        )
        val overlay = TutorialOverlay(this, steps,
            onStepShown = { tab -> select(tab, true) },
            onFinished = {
                tutorial = null
                tutorialBack.isEnabled = false
                prefs.edit().putBoolean("tutorialDone", true).apply()
                select(0, true)
            })
        tutorial = overlay
        tutorialBack.isEnabled = true
        findViewById<ViewGroup>(R.id.root).addView(
            overlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        overlay.show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
        select(0, true)
    }

    override fun onResume() {
        super.onResume()
        nav.refreshPowerState()
        aurora.start() // reavalia economia de bateria / animações desligadas
        if (tutorial == null) appUpdater.onResume()
        glassCards.forEach { it.refreshPowerState() }
    }

    // ao abrir ou voltar para o app, já puxa o link copiado
    // (o Android só libera a área de transferência quando a janela ganha foco)
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) urlInput.post { if (hasWindowFocus()) autoPaste() }
    }

    override fun onDestroy() {
        aurora.release()
        super.onDestroy()
    }

    // ---------- janela / barra de vidro ----------

    private fun setupInsets() {
        val root = findViewById<View>(R.id.root)
        val lp = nav.layoutParams as FrameLayout.LayoutParams
        val baseBottom = lp.bottomMargin
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val b = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            content.setPadding(b.left, b.top, b.right, 0)
            lp.bottomMargin = baseBottom + b.bottom
            nav.layoutParams = lp
            syncLens()
            insets
        }
    }

    private fun setupNav() {
        nav.backdrop = content
        lens.backdrop = scene
        content.onContentChanged = { nav.invalidate() }
        scene.onContentChanged = { lens.onBackdropChanged() }
        tabs.forEachIndexed { i, t -> t.setOnClickListener { select(i, true) } }
        nav.doOnLayout {
            val pad = dp(6)
            tabW = (nav.width - 2 * pad) / 3
            lensW = minOf(tabW, dp(108))
            lens.setRest(lensW.toFloat(), (nav.height - 2 * pad).toFloat(), dp(32))
            syncLens()
            select(current, false)
        }
    }

    /** A lente é maior que a barra (sobra 32dp em volta) para poder "saltar" para fora dela. */
    private fun syncLens() {
        if (tabW == 0) return
        val ext = dp(32)
        val navLp = nav.layoutParams as FrameLayout.LayoutParams
        val lp = lens.layoutParams as FrameLayout.LayoutParams
        lp.gravity = Gravity.BOTTOM or Gravity.START
        lp.width = lensW + 2 * ext
        lp.height = nav.height + 2 * ext
        lp.marginStart = navLp.marginStart + dp(6) - ext
        lp.bottomMargin = navLp.bottomMargin - ext
        lens.layoutParams = lp
    }

    /** Acha todos os cards de vidro da tela para ligá-los ao fundo animado. */
    private fun collectGlass(v: View) {
        when (v) {
            is GlassCard -> glassCards += v.glass
            is GlassRadioGroup -> glassCards += v.glass
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) collectGlass(v.getChildAt(i))
    }

    private fun select(i: Int, animate: Boolean) {
        if (selecting && i != 1) exitSelection()
        val prev = current
        current = i
        val moved = animate && prev != i
        aurora.setTab(i, moved)

        tabs.forEachIndexed { idx, t ->
            val color = if (idx == i) accent else tabOff
            (t.getChildAt(0) as ImageView).imageTintList = ColorStateList.valueOf(color)
            (t.getChildAt(1) as TextView).setTextColor(color)
        }

        val targetX = (i * tabW + (tabW - lensW) / 2).toFloat()
        if (moved) {
            lens.animateTo(targetX)
            nav.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        } else {
            lens.snapTo(targetX)
        }

        pages.forEachIndexed { idx, p ->
            if (idx == i) {
                p.visibility = View.VISIBLE
                if (moved) {
                    p.alpha = 0f
                    p.animate().alpha(1f).setDuration(180).start()
                } else p.alpha = 1f
            } else {
                p.animate().cancel()
                p.visibility = View.GONE
            }
        }

        if (i == 1) refreshHistory()
        if (i == 2) refreshVersion()
    }

    // ---------- início ----------

    private fun setupHome() {
        btn.isEnabled = false
        status.setText(R.string.status_starting)
        setupHomeExtras()
        btn.setOnClickListener {
            val url = extractUrl(urlInput.text.toString())
            if (!isLink(url)) {
                status.setText(R.string.status_invalid_link)
            } else download(url)
        }
    }

    private fun handleShare(i: Intent?) {
        if (i?.action == Intent.ACTION_SEND) {
            i.getStringExtra(Intent.EXTRA_TEXT)?.let { urlInput.setText(extractUrl(it)) }
        }
    }

    private fun extractUrl(text: String): String =
        Regex("https?://\\S+").find(text)?.value ?: text.trim().let {
            // "vt.tiktok.com/abc" sem https também vale
            if (Regex("^[\\w-]+(\\.[\\w-]+)+/\\S*$").matches(it)) "https://$it" else it
        }

    private fun isLink(url: String): Boolean =
        Regex("^https?://[^\\s/]+\\.\\S+$", RegexOption.IGNORE_CASE).matches(url)

    private fun currentFmt(): Int = fmtOnce ?: prefs.getInt("fmt", 0)

    private fun initEngine() {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    YoutubeDL.getInstance().init(applicationContext)
                    FFmpeg.getInstance().init(applicationContext)
                    true
                } catch (e: Exception) {
                    status.post { status.text = getString(R.string.status_init_error, e.message) }
                    false
                }
            }
            ready = ok
            updateButton()
            if (ok) {
                val last = prefs.getLong("lastUpdate", 0L)
                val switchChannel = prefs.getString("ch", "") != "nightly"
                if (switchChannel) {
                    // primeira vez nesta versão: pega o yt-dlp mais novo (nightly) antes de começar
                    btn.isEnabled = false
                    status.setText(R.string.status_updating_once)
                    withContext(Dispatchers.IO) { updateNow() }
                    updateButton()
                }
                preview.engineReady()
                status.text = ""
                if (!switchChannel && System.currentTimeMillis() - last > 24L * 60 * 60 * 1000) {
                    // espera um pouco: não disputa rede nem o yt-dlp com a primeira prévia
                    lifecycleScope.launch {
                        delay(10_000)
                        updateEngine(false)
                    }
                }
            }
        }
    }

    private fun download(url: String) {
        if (!ready || downloading) return
        if (DownloadService.busy) {
            Toast.makeText(this, R.string.busy_wait, Toast.LENGTH_SHORT).show()
            return
        }
        askNotificationPermission()
        DownloadService.start(applicationContext)
        downloading = true
        btn.isEnabled = false
        setBtnBusy(true)
        btn.setText(R.string.btn_downloading)
        progress.progress = 0
        status.setText(R.string.status_downloading)
        val fmt = currentFmt()
        showingResult = false
        resultActions.visibility = View.GONE
        lastSaved = emptyList()

        // escopo do app: continua mesmo que a tela seja recriada
        DownloadService.scope.launch {
            var saved = false
            val msg = withContext(Dispatchers.IO) {
                synchronized(detail) { detail.setLength(0) }
                try {
                    val dir = File(cacheDir, "dl").apply { deleteRecursively(); mkdirs() }
                    var done = false

                    // link direto de imagem (.jpg, .png, .webp, .gif)
                    if (isImageUrl(url)) {
                        setStatus(getString(R.string.status_downloading_image))
                        val raw = url.substringBefore('?').substringAfterLast('/')
                        val fname = raw.replace(Regex("[^\\p{L}\\p{N}._-]"), "").ifBlank { "image.jpg" }
                        downloadDirect(url, File(dir, fname))
                        done = true
                    }
                    // TikTok: pergunta ao tikwm se é um post de fotos (a prévia já consultou,
                    // então normalmente vem do cache). Se for, nem chama o yt-dlp.
                    if (!done && isTiktok(url)) {
                        val peek = TikwmClient.fetch(url, retryFailed = false)
                        if (peek != null && peek.images.isNotEmpty()) {
                            setStatus(getString(if (fmt == 2) R.string.status_downloading_audio else R.string.status_downloading_photos))
                            done = downloadTiktokFallback(url, fmt, dir)
                            if (!done) { dir.deleteRecursively(); dir.mkdirs() }
                        }
                    }

                    if (!done) try {
                        runSmart(url, fmt, dir)
                    } catch (first: Exception) {
                        DownloadService.checkCancelled()
                        note("yt-dlp (1st attempt): ${first.message}")
                        try {
                            note("yt-dlp version: ${YoutubeDL.getInstance().version(applicationContext)}")
                        } catch (e: Exception) { /* ignora */ }
                        var ok = false
                        // 0) posts de imagem não têm mp4/m4a: tenta de novo sem restringir o formato
                        val fm = first.message.orEmpty()
                        if (fm.contains("Requested format", true) || fm.contains("No video formats", true)) {
                            try {
                                dir.deleteRecursively(); dir.mkdirs()
                                runSmart(url, fmt, dir, anyFormat = true)
                                ok = true
                            } catch (e: Exception) {
                                note("yt-dlp (any format): ${e.message}")
                            }
                        }
                        // 1) atualiza o yt-dlp (no máximo 1x a cada 30 min) e tenta de novo
                        if (!ok && System.currentTimeMillis() - prefs.getLong("lastHeal", 0L) > 30L * 60 * 1000) {
                            prefs.edit().putLong("lastHeal", System.currentTimeMillis()).apply()
                            setStatus(getString(R.string.status_failed_updating))
                            val upErr = updateNow()
                            if (upErr == null) {
                                prefs.edit().remove("ytClient").apply()
                                try {
                                    dir.deleteRecursively(); dir.mkdirs()
                                    runSmart(url, fmt, dir)
                                    ok = true
                                } catch (e: Exception) {
                                    note("yt-dlp (after update): ${e.message}")
                                }
                            } else {
                                note("Failed to update yt-dlp: $upErr")
                            }
                        } else if (!ok) {
                            note("yt-dlp update skipped (done less than 30 min ago).")
                        }
                        // 2) TikTok: caminho alternativo
                        if (!ok && isTiktok(url)) {
                            setStatus(getString(R.string.status_trying_alt))
                            dir.deleteRecursively(); dir.mkdirs()
                            ok = downloadTiktokFallback(url, fmt, dir)
                        }
                        if (!ok) throw first
                    }
                    val all = dir.listFiles()?.filter { it.isFile } ?: emptyList()
                    fun mimeOf(f: File) = MimeTypeMap.getSingleton()
                        .getMimeTypeFromExtension(f.extension.lowercase()) ?: "video/mp4"
                    // vídeo/áudio: salva só o mais novo (como antes); sem vídeo: salva todas as fotos
                    val media = all.filter { mimeOf(it).startsWith("video/") || mimeOf(it).startsWith("audio/") }
                    val picked = if (media.isNotEmpty()) listOf(media.maxByOrNull { it.lastModified() }!!)
                    else all.filter { mimeOf(it).startsWith("image/") }.sortedBy { it.name }
                    if (picked.isEmpty()) throw Exception("file not found")
                    val toSave = picked.map { visibleName(it) }
                    DownloadService.checkCancelled()
                    lastSaved = toSave.map { f ->
                        val m = mimeOf(f)
                        val uri = saveToDownloads(f, m)
                        addHistory(f.name, uri.toString(), m, url)
                        uri.toString() to m
                    }
                    saved = true
                    if (toSave.size == 1) getString(R.string.saved_one, toSave[0].name)
                    else resources.getQuantityString(R.plurals.saved_photos, toSave.size, toSave.size)
                } catch (e: Exception) {
                    val hasDetail = synchronized(detail) { detail.isNotEmpty() }
                    if (DownloadService.cancelled) getString(R.string.status_cancelled)
                    else friendly(e) + if (hasDetail) "\n" + getString(R.string.details_hint) else ""
                }
            }
            status.text = msg
            DownloadService.finish(applicationContext, saved, msg, lastSaved.firstOrNull())
            downloading = false
            setBtnBusy(false)
            updateButton()
            showingResult = true
            resultActions.visibility = if (saved) View.VISIBLE else View.GONE
            // o botão acompanha o tipo do que acabou de ser baixado
            val mime = lastSaved.firstOrNull()?.second.orEmpty()
            findViewById<Button>(R.id.anotherBtn).setText(
                when {
                    mime.startsWith("audio/") -> R.string.action_another_audio
                    mime.startsWith("image/") && lastSaved.size > 1 -> R.string.action_another_photos
                    mime.startsWith("image/") -> R.string.action_another_image
                    else -> R.string.action_another
                }
            )
            if (saved && howOpen) setHowOpen(false, true) // depois do 1º download o guia recolhe
        }
    }

    // ---------- detalhes do erro (toque no texto de status) ----------

    private val detail = StringBuilder()

    private fun note(text: String) {
        synchronized(detail) { detail.append(text.take(600)).append("\n\n") }
    }

    private fun showDetails() {
        val text = synchronized(detail) { detail.toString().trim() }
        if (text.isEmpty()) return
        GlassDialog.show(
            activity = this,
            title = getString(R.string.details_title),
            message = text,
            positive = getString(R.string.details_copy),
            negative = getString(R.string.details_close)
        ) {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("error", text))
            Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
        }
    }

    private fun isImageUrl(url: String): Boolean =
        Regex("\\.(jpe?g|png|webp|gif)(\\?.*)?$", RegexOption.IGNORE_CASE).containsMatchIn(url.trim())

    private fun isTiktok(url: String): Boolean =
        url.contains("tiktok", ignoreCase = true) || Regex("/video/\\d{15,}").containsMatchIn(url)

    private fun setStatus(text: String) {
        status.post {
            status.text = text
            progress.progress = 0
        }
    }

    private fun isYoutube(url: String): Boolean =
        Regex("(youtube\\.com|youtu\\.be|youtube-nocookie\\.com)", RegexOption.IGNORE_CASE).containsMatchIn(url)

    /**
     * O YouTube hoje exige um interpretador de JavaScript (deno/quickjs) que o yt-dlp do Android
     * não traz; sem ele o cliente padrão vem sem formatos e dá 403. O cliente "android_vr" não
     * precisa de JS, então é o primeiro da fila; se falhar, cai no cliente padrão.
     */
    private fun runSmart(url: String, fmt: Int, dir: File, anyFormat: Boolean = false) {
        if (!isYoutube(url)) { runYtdlp(url, fmt, dir, anyFormat); return }
        // ordem inicial: com QuickJS o cliente padrão é o melhor; sem ele, android_vr (não precisa de JS)
        val order = if (quickJsPath() != null) listOf<String?>(null, "android_vr")
                    else listOf<String?>("android_vr", null)
        // aprendizado: o último cliente que funcionou (válido por 12 h) vai na frente
        val savedAt = prefs.getLong("ytClientAt", 0L)
        val saved = prefs.getString("ytClient", null)
        val fresh = saved != null && System.currentTimeMillis() - savedAt < 12L * 60 * 60 * 1000
        val first: String? = if (fresh) (if (saved == "default") null else saved) else order[0]
        val clients = listOf(first) + order.filter { it != first }
        var lastErr: Exception? = null
        for (client in clients) {
            try {
                dir.deleteRecursively(); dir.mkdirs()
                runYtdlp(url, fmt, dir, anyFormat, client)
                prefs.edit().putString("ytClient", client ?: "default")
                    .putLong("ytClientAt", System.currentTimeMillis()).apply()
                return
            } catch (e: Exception) {
                note("YouTube (${client ?: "default client"}): ${e.message}")
                lastErr = e
            }
        }
        throw lastErr!!
    }

    /** Se existir um `qjs` (QuickJS) empacotado como libqjs.so, o yt-dlp passa a usá-lo. */
    private fun quickJsPath(): String? =
        File(applicationInfo.nativeLibraryDir, "libqjs.so").takeIf { it.exists() }?.absolutePath

    private fun runYtdlp(url: String, fmt: Int, dir: File, anyFormat: Boolean = false, ytClient: String? = null) {
        val req = YoutubeDLRequest(url).apply {
            if (ytClient != null) addOption("--extractor-args", "youtube:player_client=$ytClient")
            if (isYoutube(url)) quickJsPath()?.let { addOption("--js-runtimes", "quickjs:$it") }
            // tira pontos e espaços do começo ANTES do corte em 80, para as hashtags não se perderem
            addCommands(listOf(
                "--replace-in-metadata", "title",
                "^[\\s.\\u00b7\\u2022\\u2024-\\u2026\\u22ef\\u3002\\u200b-\\u200f\\u2060\\ufeff\\u3164\\u2800_-]+", ""
            ))
            addOption("-o", dir.absolutePath + "/%(title|__semtitulo).80s.%(ext)s")
            addOption("--no-mtime")
            addOption("--no-playlist")
            if (!anyFormat) when (fmt) {
                1 -> {
                    addOption("-f", "bv*[height<=720][ext=mp4]+ba[ext=m4a]/b[height<=720][ext=mp4]/b[height<=720]/b")
                    addOption("--merge-output-format", "mp4")
                }
                2 -> {
                    addOption("-x")
                    addOption("--audio-format", "mp3")
                    addOption("--audio-quality", "0")
                }
                else -> {
                    addOption("-f", "bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/b")
                    addOption("--merge-output-format", "mp4")
                }
            }
        }
        var last = -1
        var lastEta = -1L
        DownloadService.checkCancelled()
        YoutubeDL.getInstance().execute(req, "dl") { p, eta, _ ->
            val v = p.toInt().coerceIn(0, 100)
            if (v != last || eta != lastEta) {
                last = v
                lastEta = eta
                DownloadService.update(applicationContext, v, progressText(v, eta))
                progress.post { setProgressUi(v, eta) }
            }
        }
    }

    /** Plano B do TikTok: pega o link direto do vídeo (sem marca d'água) e baixa. */
    private fun downloadTiktokFallback(url: String, fmt: Int, dir: File): Boolean {
        // o TikwmClient já espaça os pedidos (limite de ~1/s) e guarda o motivo da falha
        var info = TikwmClient.fetch(url)
        var tries = 1
        while (info == null && tries < 3) {
            info = TikwmClient.fetch(url)
            tries++
        }
        if (info == null) {
            note("TikTok fallback: no response after $tries attempts (${TikwmClient.lastError ?: "unknown reason"}).")
            return false
        }
        // post de fotos: baixa todas as imagens (no modo MP3 segue para o áudio)
        if (fmt != 2 && info.images.isNotEmpty()) {
            val base = info.title.replace(Regex("[^\\p{L}\\p{N} #_-]"), "").trim().take(40).ifBlank { "YutaDL" }
            var count = 0
            info.images.forEachIndexed { i, img ->
                val ext = Regex("\\.(jpe?g|png|webp|heic)", RegexOption.IGNORE_CASE)
                    .find(img.substringBefore('?'))?.groupValues?.get(1)?.lowercase() ?: "jpg"
                try {
                    downloadDirect(img, File(dir, "$base-${i + 1}.$ext"))
                    count++
                } catch (e: Exception) {
                    note("Photo ${i + 1}: ${e.message}")
                }
            }
            return count > 0
        }
        val src = when (fmt) {
            2 -> info.music
            1 -> info.video ?: info.videoHd
            else -> info.videoHd ?: info.video
        }
        if (src == null) {
            note("TikTok fallback: the response had no video/audio link.")
            return false
        }
        val ext = if (fmt == 2) "mp3" else "mp4"
        // vazio vira "YutaDL_data_hora" na hora de salvar
        val name = info.title.replace(Regex("[^\\p{L}\\p{N} #_-]"), "").trim().take(60)
        val dest = File(dir, "$name.$ext")
        return try {
            downloadDirect(src, dest)
            val okSize = dest.length() > 0
            if (!okSize) note("TikTok fallback: downloaded file is empty.")
            okSize
        } catch (e: Exception) {
            note("TikTok fallback (download): ${e.message}")
            false
        }
    }

    private fun downloadDirect(src: String, dest: File) {
        val c = URL(src).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 20000
        c.instanceFollowRedirects = true
        c.setRequestProperty(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
        )
        val total = c.contentLengthLong
        c.inputStream.use { input ->
            dest.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var sum = 0L
                var last = -1
                val start = android.os.SystemClock.elapsedRealtime()
                while (true) {
                    DownloadService.checkCancelled()
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    sum += n
                    if (total > 0) {
                        val p = (sum * 100 / total).toInt()
                        if (p != last) {
                            last = p
                            // estimativa pela velocidade média, depois de 1 s de download
                            val elapsed = android.os.SystemClock.elapsedRealtime() - start
                            val eta = if (elapsed >= 1000) (total - sum) * elapsed / sum / 1000 else -1L
                            DownloadService.update(applicationContext, p, progressText(p, eta))
                            progress.post { setProgressUi(p, eta) }
                        }
                    }
                }
            }
        }
        c.disconnect()
    }

    private fun friendly(e: Exception): String {
        val m = e.message.orEmpty()
        return when {
            m.contains("Unable to extract", true) ->
                getString(R.string.err_unable_extract)
            m.contains("private", true) || m.contains("log in", true) || m.contains("login", true) ->
                getString(R.string.err_private)
            m.contains("Unsupported URL", true) -> getString(R.string.err_unsupported)
            m.contains("403", true) || m.contains("JavaScript runtime", true) ->
                getString(R.string.err_youtube_blocked)
            m.contains("resolve host", true) || m.contains("timed out", true) || m.contains("Network", true) ->
                getString(R.string.err_no_connection)
            else -> getString(R.string.err_generic, m.lineSequence().firstOrNull().orEmpty().take(200))
        }
    }

    // nome começando com ponto vira arquivo oculto no Android
    private fun visibleName(file: File): File {
        var base = file.nameWithoutExtension.dropWhile {
            it == '.' || it.isWhitespace() || Character.getType(it) == Character.FORMAT.toInt()
        }
        // sobrou só pontuação (ou nada): usa data e hora
        if (base == "__semtitulo" || base.none { it.isLetterOrDigit() || it.isSurrogate() }) {
            base = "YutaDL_" + java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm", java.util.Locale.US)
                .format(java.util.Date())
        }
        if (base == file.nameWithoutExtension) return file
        var target = File(file.parentFile, "$base.${file.extension}")
        var n = 2
        while (target.exists()) target = File(file.parentFile, "${base}_${n++}.${file.extension}")
        return if (file.renameTo(target)) target else file
    }

    private fun saveToDownloads(file: File, mime: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, file.name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw Exception("could not save to Downloads")
        contentResolver.openOutputStream(uri)!!.use { out ->
            file.inputStream().use { it.copyTo(out) }
        }
        file.delete()
        return uri
    }

    // ---------- histórico ----------

    private fun addHistory(name: String, uri: String, mime: String, src: String) {
        val old = JSONArray(prefs.getString("history", "[]"))
        val out = JSONArray()
        out.put(JSONObject().put("n", name).put("u", uri).put("m", mime).put("s", src))
        for (i in 0 until minOf(old.length(), 99)) out.put(old.get(i))
        prefs.edit().putString("history", out.toString()).apply()
    }

    private fun openLink(url: String, fallback: String? = null) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            if (fallback != null) openLink(fallback)
            else Toast.makeText(this, R.string.toast_cant_open_link, Toast.LENGTH_SHORT).show()
        }
    }

    // a linha "afunda" levemente enquanto o dedo está sobre ela
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun pressFeedback(v: View) {
        v.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN ->
                    view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start()
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(160)
                        .setInterpolator(OvershootInterpolator(2f)).start()
            }
            false
        }
    }

    // seleção e exclusão -------------------------------------------------

    private class RowRefs(val row: GlassCard, val dot: ImageView, val more: View, var wasSel: Boolean = false)

    private val rowRefs = mutableMapOf<String, RowRefs>()
    private val rowGlass = mutableListOf<GlassSurface>()
    private var barShown = false
    private var selecting = false
    private val selected = linkedSetOf<String>()
    private var pendingSystemDelete: Set<String> = emptySet()

    // botão Voltar fecha a seleção em vez de sair do app
    private val selectionBack = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { exitSelection() }
    }

    // plano B (Android 11+): se o app não for dono de algum arquivo, o próprio sistema pede a confirmação
    private val deleteRequest = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        val pending = pendingSystemDelete
        pendingSystemDelete = emptySet()
        if (res.resultCode == RESULT_OK) {
            removeFromHistory(pending)
            Toast.makeText(this, R.string.del_done, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(
                this, resources.getQuantityString(R.plurals.del_partial, pending.size, pending.size), Toast.LENGTH_LONG
            ).show()
        }
        refreshHistory()
    }

    private fun setupHistory() {
        // as linhas são criadas em refreshHistory(); o clique é ligado em cada uma
        findViewById<View>(R.id.selCancel).setOnClickListener { exitSelection() }
        findViewById<View>(R.id.selAll).setOnClickListener {
            val all = historyItems.map { it.uri }
            if (selected.containsAll(all)) exitSelection()
            else {
                selected.addAll(all)
                updateSelectionUi()
            }
        }
        findViewById<View>(R.id.selDelete).setOnClickListener { confirmDeleteSelected() }
        findViewById<EditText>(R.id.historySearch).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                historyQuery = s?.toString()?.trim().orEmpty()
                refreshHistory()
            }
        })
        findViewById<View>(R.id.historyPaste).setOnClickListener {
            select(0, true)
            pasteFromClipboard()
        }
    }

    private fun loadHistory(): List<HItem> = try {
        val arr = JSONArray(prefs.getString("history", "[]"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            HItem(o.getString("n"), o.getString("u"), o.optString("m", "video/mp4"), o.optString("s"))
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun removeFromHistory(uris: Set<String>) {
        if (uris.isEmpty()) return
        val keep = JSONArray()
        loadHistory().filter { it.uri !in uris }.forEach {
            keep.put(JSONObject().put("n", it.name).put("u", it.uri).put("m", it.mime).put("s", it.src))
        }
        prefs.edit().putString("history", keep.toString()).apply()
    }

    private fun startSelection(first: HItem) {
        selecting = true
        selected.clear()
        selected += first.uri
        updateSelectionUi()
    }

    private fun toggleSelection(item: HItem) {
        if (!selected.add(item.uri)) selected.remove(item.uri)
        if (selected.isEmpty()) exitSelection() else updateSelectionUi()
    }

    private fun exitSelection() {
        if (!selecting) return
        selecting = false
        selected.clear()
        updateSelectionUi()
    }

    private fun updateSelectionUi() {
        selectionBack.isEnabled = selecting
        animateSelectBar(selecting)
        findViewById<TextView>(R.id.historyHint).setText(if (selecting) R.string.history_hint_select else R.string.history_hint)
        val n = selected.size
        findViewById<TextView>(R.id.historySelCount).text = resources.getQuantityString(R.plurals.selected_count, n, n)
        rowRefs.forEach { (uri, r) ->
            val sel = uri in selected
            r.row.glass.setSelected(sel, true)
            r.dot.visibility = if (selecting) View.VISIBLE else View.GONE
            r.more.visibility = if (selecting) View.GONE else View.VISIBLE
            r.dot.setBackgroundResource(if (sel) R.drawable.bg_hist_dot_on else R.drawable.bg_hist_dot_off)
            r.dot.setImageResource(if (sel) R.drawable.ic_hist_check else 0)
            if (sel != r.wasSel) {
                r.wasSel = sel
                if (sel && selecting) {
                    // o check "pula" ao marcar
                    r.dot.scaleX = 0.5f
                    r.dot.scaleY = 0.5f
                    r.dot.animate().scaleX(1f).scaleY(1f).setDuration(260)
                        .setInterpolator(OvershootInterpolator(3f)).start()
                }
            }
        }
    }

    /** A barra de seleção desce suave sobre o título (e o título some junto). */
    private fun animateSelectBar(show: Boolean) {
        if (show == barShown) return
        barShown = show
        val bar = findViewById<View>(R.id.historySelectBar)
        val title = findViewById<View>(R.id.historyTitle)
        bar.animate().cancel()
        title.animate().cancel()
        if (show) {
            bar.alpha = 0f
            bar.translationY = -dp(10).toFloat()
            bar.visibility = View.VISIBLE
            bar.animate().alpha(1f).translationY(0f).setDuration(240)
                .setInterpolator(DecelerateInterpolator()).start()
            title.animate().alpha(0f).setDuration(120).start()
        } else {
            bar.animate().alpha(0f).translationY(-dp(10).toFloat()).setDuration(160)
                .withEndAction { if (!barShown) bar.visibility = View.GONE }.start()
            title.animate().alpha(1f).setDuration(200).start()
        }
    }

    private fun confirmDeleteSelected() {
        val items = historyItems.filter { it.uri in selected }
        if (items.isEmpty()) return
        showDeleteDialog(
            resources.getQuantityString(R.plurals.del_sel_title, items.size, items.size),
            getString(R.string.del_sel_message),
            items
        )
    }

    private fun confirmDeleteAll() {
        val items = loadHistory()
        if (items.isEmpty()) {
            Toast.makeText(this, R.string.del_none, Toast.LENGTH_SHORT).show()
            return
        }
        showDeleteDialog(
            getString(R.string.del_all_title),
            resources.getQuantityString(R.plurals.del_all_message, items.size, items.size),
            items
        )
    }

    /** Aviso antes de apagar: os arquivos também somem do celular (e da galeria). */
    private fun showDeleteDialog(title: String, message: String, items: List<HItem>) {
        GlassDialog.show(
            activity = this,
            title = title,
            message = message,
            positive = getString(R.string.btn_delete),
            negative = getString(R.string.btn_cancel),
            danger = true,
            iconRes = R.drawable.ic_hist_trash
        ) { deleteItems(items) }
    }

    private fun deleteItems(items: List<HItem>) {
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                HistoryDeleter.delete(this@MainActivity, items.map { it.uri })
            }
            removeFromHistory(r.removed)
            exitSelection()
            refreshHistory()
            if (r.failed.isEmpty()) {
                Toast.makeText(this@MainActivity, R.string.del_done, Toast.LENGTH_SHORT).show()
            } else {
                askSystemToDelete(r.failed)
            }
        }
    }

    private fun askSystemToDelete(failed: List<String>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val pi = MediaStore.createDeleteRequest(contentResolver, failed.map { Uri.parse(it) })
                pendingSystemDelete = failed.toSet()
                deleteRequest.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                return
            } catch (e: Exception) {
                // cai no aviso abaixo
            }
        }
        Toast.makeText(
            this, resources.getQuantityString(R.plurals.del_partial, failed.size, failed.size), Toast.LENGTH_LONG
        ).show()
    }

    private fun openHistoryItem(item: HItem) {
        try {
            val view = Intent(Intent.ACTION_VIEW)
                .setDataAndType(Uri.parse(item.uri), item.mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(NativePlayer.target(this, view, item.mime))
        } catch (e: Exception) {
            Toast.makeText(this, R.string.toast_cant_open_file, Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshHistory() {
        val all = loadHistory()
        historyItems = all.filter { it.name.contains(historyQuery, ignoreCase = true) }
        selected.retainAll(historyItems.map { it.uri }.toSet())
        if (selecting && selected.isEmpty()) selecting = false
        historyList.removeAllViews()
        rowRefs.clear()
        glassCards.removeAll(rowGlass)
        rowGlass.clear()
        historyItems.forEach { item ->
            val row = GlassCard(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(10), dp(10), dp(10))
                glass.host = content
                glass.backdrop = aurora
                glass.setSelected(item.uri in selected, false)
            }
            glassCards += row.glass
            rowGlass += row.glass
            val thumb = FrameLayout(this).apply {
                setBackgroundColor(0xff162426.toInt())
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: View, outline: android.graphics.Outline) {
                        outline.setRoundRect(0, 0, v.width, v.height, dp(14).toFloat())
                    }
                }
                clipToOutline = true
            }
            val image = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            thumb.addView(image, FrameLayout.LayoutParams(-1, -1))
            val icon = TextView(this).apply {
                text = if (item.mime.startsWith("video/")) "▶" else if (item.mime.startsWith("audio/")) "♫" else "▧"
                gravity = Gravity.CENTER
                textSize = 20f
                setTextColor(Color.WHITE)
                setShadowLayer(dp(3).toFloat(), 0f, 0f, Color.BLACK)
            }
            thumb.addView(icon, FrameLayout.LayoutParams(-1, -1))
            val time = TextView(this).apply {
                textSize = 10f
                setTextColor(Color.WHITE)
                setPadding(dp(5), dp(1), dp(5), dp(1))
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(6).toFloat()
                    setColor(0xB3000000.toInt())
                }
                visibility = View.GONE
            }
            thumb.addView(time, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, dp(4), dp(4))
            })
            // bolinha de seleção (só aparece no modo de seleção)
            val dot = ImageView(this).apply {
                visibility = View.GONE
                setBackgroundResource(R.drawable.bg_hist_dot_off)
                setPadding(dp(4), dp(4), dp(4), dp(4))
            }
            thumb.addView(dot, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.START).apply {
                setMargins(dp(6), dp(6), 0, 0)
            })
            row.addView(thumb, LinearLayout.LayoutParams(dp(96), dp(64)))
            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
            }
            labels.addView(TextView(this).apply {
                text = item.name.substringBeforeLast('.')
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(Color.WHITE)
                textSize = 15f
            })
            val info = TextView(this).apply {
                textSize = 12f
                setTextColor(0xffb9c4d4.toInt())
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, 0)
            }
            line.addView(formatChip(item))
            line.addView(info, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            labels.addView(line)
            lifecycleScope.launch {
                val meta = withContext(Dispatchers.IO) { loadMeta(item) }
                info.text = describe(meta)
                if (meta.durationMs > 0) {
                    val s = (meta.durationMs + 500) / 1000
                    time.text = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
                        else "%d:%02d".format(s / 60, s % 60)
                    time.visibility = View.VISIBLE
                }
            }
            row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            val more = TextView(this).apply {
                text = "⋮"
                textSize = 22f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                contentDescription = getString(R.string.cd_more)
                isClickable = true
                isFocusable = true
                setOnClickListener { showItemMenu(item, image) }
            }
            row.addView(more, LinearLayout.LayoutParams(dp(44), dp(44)))
            val params = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
            row.setOnClickListener {
                if (selecting) toggleSelection(item)
                else if (item.mime.startsWith("video/")) VideoPlayer(this).openLocal(Uri.parse(item.uri), item.name)
                else openHistoryItem(item)
            }
            // segurar: abre a seleção (ou alterna o item, se a seleção já estiver aberta)
            row.setOnLongClickListener {
                row.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                if (selecting) toggleSelection(item) else startSelection(item)
                true
            }
            pressFeedback(row)
            rowRefs[item.uri] = RowRefs(row, dot, more, item.uri in selected)
            historyList.addView(row, params)
            if (item.mime.startsWith("video/") || item.mime.startsWith("image/")) {
                val cached = thumbCache.get(item.uri)
                if (cached != null) image.setImageBitmap(cached)
                else lifecycleScope.launch {
                    val bmp = withContext(Dispatchers.IO) {
                        runCatching {
                            contentResolver.loadThumbnail(Uri.parse(item.uri), android.util.Size(dp(192), dp(128)), null)
                        }.getOrNull()
                    }
                    if (bmp != null) {
                        thumbCache.put(item.uri, bmp)
                        image.setImageBitmap(bmp)
                    }
                }
            }
        }
        historyEmpty.setText(if (all.isEmpty()) R.string.history_empty else R.string.search_empty)
        historyEmpty.visibility = if (historyItems.isEmpty()) View.VISIBLE else View.GONE
        findViewById<View>(R.id.historyPaste).visibility = if (all.isEmpty()) View.VISIBLE else View.GONE
        findViewById<View>(R.id.historySearch).visibility = if (all.isEmpty()) View.GONE else View.VISIBLE
        updateSelectionUi()
    }

    // ---------- formato ----------

    private fun setupFormat() {
        updateFormatPill()
        formatPill.setOnClickListener {
            GlassDialog.showChoice(
                activity = this,
                title = getString(R.string.nav_format),
                subtitle = getString(R.string.format_this_video),
                options = listOf(
                    getString(R.string.fmt_best), getString(R.string.fmt_720), getString(R.string.fmt_mp3)
                ),
                selected = currentFmt(),
                checkLabel = getString(R.string.format_default),
                confirmLabel = getString(R.string.btn_confirm)
            ) { i, asDefault ->
                if (asDefault) {
                    prefs.edit().putInt("fmt", i).apply()
                    fmtOnce = null
                } else fmtOnce = i
                updateFormatPill()
            }
        }
    }

    // ---------- ações: resultado e itens do histórico ----------

    private fun setupResultActions() {
        findViewById<View>(R.id.openBtn).setOnClickListener {
            val (uri, mime) = lastSaved.firstOrNull() ?: return@setOnClickListener
            val item = HItem(getString(R.string.preview_default_video), uri, mime)
            if (mime.startsWith("video/")) VideoPlayer(this).openLocal(Uri.parse(uri), item.name)
            else openHistoryItem(item)
        }
        findViewById<View>(R.id.shareBtn).setOnClickListener { share(lastSaved) }
        findViewById<View>(R.id.historyBtn).setOnClickListener { select(1, true) }
        findViewById<View>(R.id.anotherBtn).setOnClickListener { urlInput.text.clear() }
        urlInput.setOnFocusChangeListener { _, focused -> if (focused) autoPaste() }
        urlInput.setOnClickListener { autoPaste() }
    }

    private fun share(files: List<Pair<String, String>>) {
        if (files.isEmpty()) return
        val uris = ArrayList(files.map { Uri.parse(it.first) })
        val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE)
        send.type = files.map { it.second }.distinct().singleOrNull() ?: "*/*"
        if (uris.size == 1) send.putExtra(Intent.EXTRA_STREAM, uris[0])
        else send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        val clip = ClipData.newRawUri("", uris[0])
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        send.clipData = clip
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, getString(R.string.action_share)))
    }

    private fun extensionOf(item: HItem): String =
        item.name.substringAfterLast('.', item.mime.substringAfter('/')).uppercase()

    private fun formatChip(item: HItem) = TextView(this).apply {
        text = extensionOf(item)
        textSize = 11f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(0xff93d3df.toInt())
        setPadding(dp(7), dp(1), dp(7), dp(1))
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setColor(0x2E93D3DF)
        }
    }

    // lê do próprio Android, então vale também para downloads antigos
    private fun loadMeta(item: HItem): Meta = metaCache[item.uri] ?: run {
        val uri = Uri.parse(item.uri)
        var size = 0L
        var added = 0L
        runCatching {
            val columns = arrayOf(
                android.provider.MediaStore.MediaColumns.SIZE,
                android.provider.MediaStore.MediaColumns.DATE_ADDED
            )
            contentResolver.query(uri, columns, null, null, null)?.use {
                if (it.moveToFirst()) {
                    size = it.getLong(0)
                    added = it.getLong(1) * 1000
                }
            }
        }
        var duration = 0L
        if (item.mime.startsWith("video/") || item.mime.startsWith("audio/")) {
            val reader = android.media.MediaMetadataRetriever()
            try {
                reader.setDataSource(this, uri)
                duration = reader.extractMetadata(
                    android.media.MediaMetadataRetriever.METADATA_KEY_DURATION
                )?.toLongOrNull() ?: 0L
            } catch (e: Exception) {
                // arquivo apagado ou sem duração legível
            } finally {
                reader.release()
            }
        }
        Meta(size, added, duration).also { if (size > 0) metaCache[item.uri] = it }
    }

    private fun describe(meta: Meta): String {
        val parts = mutableListOf<String>()
        if (meta.size > 0) parts += android.text.format.Formatter.formatShortFileSize(this, meta.size)
        if (meta.added > 0) parts += android.text.format.DateUtils.getRelativeTimeSpanString(
            meta.added, System.currentTimeMillis(), android.text.format.DateUtils.DAY_IN_MILLIS
        ).toString()
        return parts.joinToString(" · ")
    }

    private fun showItemMenu(item: HItem, image: ImageView) {
        val actions = mutableListOf(
            ItemSheet.Action(R.drawable.ic_share, R.string.action_share) { share(listOf(item.uri to item.mime)) },
            ItemSheet.Action(R.drawable.ic_folder, R.string.action_open_folder) {
                try {
                    startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS))
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(this, R.string.toast_cant_open_file, Toast.LENGTH_SHORT).show()
                }
            }
        )
        if (item.src.isNotBlank()) {
            actions += ItemSheet.Action(R.drawable.ic_redownload, R.string.action_redownload) { redownload(item) }
        }
        actions += ItemSheet.Action(R.drawable.ic_hist_trash, R.string.btn_delete, danger = true) {
            showDeleteDialog(
                resources.getQuantityString(R.plurals.del_sel_title, 1, 1),
                getString(R.string.del_sel_message),
                listOf(item)
            )
        }
        val size = metaCache[item.uri]?.size ?: 0L
        ItemSheet.show(
            activity = this,
            thumb = (image.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap,
            title = item.name.substringBeforeLast('.'),
            chip = formatChip(item),
            detail = if (size > 0) android.text.format.Formatter.formatShortFileSize(this, size) else "",
            actions = actions
        )
    }

    private fun redownload(item: HItem) {
        if (!ready || downloading) {
            Toast.makeText(this, R.string.busy_wait, Toast.LENGTH_SHORT).show()
            return
        }
        select(0, true)
        urlInput.setText(item.src)
        if (item.mime.startsWith("audio/")) fmtOnce = 2
        updateFormatPill()
        download(item.src)
    }

    private fun updateFormatPill() {
        formatPill.setText(
            when (currentFmt()) {
                1 -> R.string.fmt_pill_720
                2 -> R.string.fmt_pill_mp3
                else -> R.string.fmt_pill_best
            }
        )
    }

    // ---------- tela Início: colar/limpar, plataforma, botão e guia ----------

    private fun setupHomeExtras() {
        urlInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = onUrlChanged()
        })
        pasteBtn.setOnClickListener {
            if (urlInput.text.isNullOrBlank()) pasteFromClipboard() else urlInput.text.clear()
        }
        // "Pronto." e afins só aparecem quando há algo a dizer
        howOpen = prefs.getBoolean("howOpen", true)
        setHowOpen(howOpen, false)
        howCard.setOnClickListener { setHowOpen(!howOpen, true) }
        onUrlChanged()
    }

    private fun pasteFromClipboard() {
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip
        val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(this)?.toString() else null
        if (text.isNullOrBlank()) {
            Toast.makeText(this, R.string.clipboard_empty, Toast.LENGTH_SHORT).show()
        } else {
            urlInput.setText(extractUrl(text))
            urlInput.setSelection(urlInput.text.length)
        }
    }

    private fun onUrlChanged() {
        val has = !urlInput.text.isNullOrBlank()
        pasteBtn.setImageResource(if (has) R.drawable.ic_clear else R.drawable.ic_paste)
        pasteBtn.contentDescription = getString(if (has) R.string.cd_clear else R.string.cd_paste)
        val url = extractUrl(urlInput.text.toString())
        val name = if (has && url.startsWith("http", ignoreCase = true)) platformOf(url) else null
        val valid = has && isLink(url)
        if (valid) lastValidUrl = url
        if (url.isEmpty()) dismissedUrl = lastValidUrl
        if (url != lastSeenUrl) {
            lastSeenUrl = url
            fmtOnce = null
            updateFormatPill()
            // sobras do download anterior somem quando o link muda
            if (!downloading && showingResult) {
                showingResult = false
                status.text = ""
                progress.progress = 0
                resultActions.visibility = View.GONE
            }
        }
        linkHint.visibility = if (has && !valid) View.VISIBLE else View.GONE
        howCard.visibility = if (valid) View.GONE else View.VISIBLE
        platformBadge.visibility = if (name == null) View.GONE else View.VISIBLE
        if (name != null) platformBadge.text = name
        updateButton()
    }

    private fun platformOf(url: String): String? = when {
        isYoutube(url) -> "YouTube"
        isTiktok(url) -> "TikTok"
        Regex("(instagram\\.com|instagr\\.am)", RegexOption.IGNORE_CASE).containsMatchIn(url) -> "Instagram"
        Regex("(facebook\\.com|fb\\.watch|fb\\.com)", RegexOption.IGNORE_CASE).containsMatchIn(url) -> "Facebook"
        else -> null
    }

    /** Baixar só fica ativo com o motor pronto, sem download em andamento e com algo no campo. */
    private fun updateButton() {
        btn.isEnabled = ready && !downloading && !DownloadService.busy && isLink(extractUrl(urlInput.text.toString()))
    }

    private fun setBtnBusy(busy: Boolean) {
        if (busy) {
            btn.backgroundTintList = ColorStateList.valueOf(Color.argb(235, 166, 225, 233))
            btn.setTextColor(Color.parseColor("#062429"))
        } else {
            btn.backgroundTintList = ContextCompat.getColorStateList(this, R.color.btn_download_tint)
            btn.setTextColor(ContextCompat.getColorStateList(this, R.color.btn_download_text))
            btn.setText(R.string.btn_download)
        }
    }

    private fun progressText(v: Int, eta: Long): String = when {
        v >= 100 -> getString(R.string.status_finishing)
        eta <= 0 -> getString(R.string.progress_only, v)
        eta < 60 -> getString(R.string.progress_eta_s, v, eta.toInt())
        else -> getString(R.string.progress_eta_min, v, (eta / 60).toInt(), (eta % 60).toInt())
    }

    private fun askNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT < 33 || prefs.getBoolean("askedNotif", false)) return
        val permission = android.Manifest.permission.POST_NOTIFICATIONS
        if (ContextCompat.checkSelfPermission(this, permission) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("askedNotif", true).apply()
            requestPermissions(arrayOf(permission), 7)
        }
    }

    // ---------- colar automático ----------

    private var lastValidUrl = ""
    private var dismissedUrl = ""

    private fun isKnownPlatform(url: String): Boolean {
        val host = Uri.parse(url).host?.lowercase() ?: return false
        return listOf("instagram.com", "tiktok.com", "youtube.com", "youtu.be", "facebook.com", "fb.watch", "fb.com", "instagr.am")
            .any { host == it || host.endsWith(".$it") }
    }

    // tela recriada com download em andamento: volta a mostrar o progresso
    private fun followDownload() {
        if (!DownloadService.busy) return
        downloading = true
        btn.isEnabled = false
        setBtnBusy(true)
        btn.setText(R.string.btn_downloading)
        lifecycleScope.launch {
            while (DownloadService.busy) {
                progress.progress = DownloadService.percent
                if (DownloadService.text.isNotEmpty()) status.text = DownloadService.text
                delay(500)
            }
            downloading = false
            setBtnBusy(false)
            updateButton()
            status.text = DownloadService.message
            showingResult = true
            lastSaved = listOfNotNull(DownloadService.file)
            resultActions.visibility = if (lastSaved.isEmpty()) View.GONE else View.VISIBLE
            refreshHistory()
        }
    }

    private fun autoPaste() {
        if (urlInput.text.isNotEmpty()) return
        val clip = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).primaryClip ?: return
        if (clip.itemCount == 0) return
        val url = extractUrl(clip.getItemAt(0).coerceToText(this)?.toString().orEmpty())
        // link privado (ex.: redefinir senha) não pode ser consultado sozinho
        if (isLink(url) && isKnownPlatform(url) && url != dismissedUrl) urlInput.setText(url)
    }

    private fun setProgressUi(v: Int, eta: Long) {
        progress.progress = v
        if (!downloading || v <= 0) return
        if (v >= 100) {
            // ainda falta converter/juntar e gravar o arquivo
            btn.setText(R.string.status_finishing)
            status.setText(R.string.status_finishing)
        } else {
            btn.text = getString(R.string.btn_downloading_pct, v)
            status.text = progressText(v, eta)
        }
    }

    private fun setHowOpen(open: Boolean, userAction: Boolean) {
        howOpen = open
        if (userAction) prefs.edit().putBoolean("howOpen", open).apply()
        listOf(howTitle, howSub, howSteps, howChevron).forEach { it.visibility = if (open) View.VISIBLE else View.GONE }
        howCollapsed.visibility = if (open) View.GONE else View.VISIBLE
        if (userAction) {
            howCard.alpha = 0f
            howCard.animate().alpha(1f).setDuration(160).start()
        }
        content.invalidate()
    }

    // ---------- ajustes ----------

    private fun refreshVersion() {
        lifecycleScope.launch {
            val v = withContext(Dispatchers.IO) {
                try { YoutubeDL.getInstance().version(applicationContext) } catch (e: Exception) { null }
            }
            versionText.text = getString(R.string.ytdlp_version, v ?: "—")
        }
    }

    /** Atualiza o yt-dlp (canal nightly, que recebe as correções dos sites primeiro). Bloqueante. */
    private fun updateNow(): String? = try {
        YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.NIGHTLY)
        prefs.edit().putLong("lastUpdate", System.currentTimeMillis()).putString("ch", "nightly").apply()
        null
    } catch (e: Exception) {
        e.message ?: "unknown error"
    }

    private fun updateEngine(manual: Boolean) {
        if (!ready) return
        if (manual) {
            settingsStatus.setText(R.string.settings_updating)
            updateBtn.isEnabled = false
        }
        lifecycleScope.launch {
            val err = withContext(Dispatchers.IO) { updateNow() }
            if (manual) {
                settingsStatus.text = if (err == null) getString(R.string.settings_updated) else getString(R.string.settings_update_failed, err)
                updateBtn.isEnabled = true
            }
            if (current == 2) refreshVersion()
        }
    }
}
