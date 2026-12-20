package com.videodl.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Plano B para TikTok quando o yt-dlp não consegue ler o vídeo: consulta o
 * serviço público tikwm.com, que devolve o link do vídeo sem marca d'água.
 * É um serviço de terceiros (pode mudar ou sair do ar a qualquer momento).
 *
 * O serviço grátis aceita ~1 pedido por segundo. Como a prévia e o download
 * consultam o mesmo link, as chamadas são feitas uma de cada vez, com
 * intervalo mínimo, e o resultado fica em cache por alguns minutos (assim o
 * download reaproveita o que a prévia já buscou). O motivo da última falha
 * fica em [lastError] para aparecer nos detalhes do erro.
 */
object TikwmClient {
    class Info(
        val title: String,
        val author: String,
        val cover: String?,
        val durationSec: Long,
        val video: String?,
        val videoHd: String?,
        val music: String?,
        val images: List<String> = emptyList()
    )

    @Volatile
    var lastError: String? = null
        private set

    private const val BASE = "https://www.tikwm.com"
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    private const val MIN_GAP_MS = 1200L
    private const val TTL_MS = 5 * 60 * 1000L   // os links diretos expiram, então o cache é curto

    private const val FAIL_MEMORY_MS = 20_000L

    private val cache = HashMap<String, Pair<Long, Info>>()
    private val failedAt = HashMap<String, Long>()
    private var lastCall = 0L

    /**
     * @param retryFailed false = se este link acabou de falhar (últimos 20 s), devolve null
     * na hora em vez de esperar outra consulta. Usado só para "espiar" se é post de fotos.
     */
    fun fetch(url: String, retryFailed: Boolean = true): Info? = synchronized(this) {
        val key = url.trim()
        val now = System.currentTimeMillis()
        cache[key]?.let { (t, info) -> if (now - t < TTL_MS) return@synchronized info }
        if (!retryFailed && now - (failedAt[key] ?: 0L) < FAIL_MEMORY_MS) return@synchronized null

        val wait = MIN_GAP_MS - (now - lastCall)
        if (wait > 0) Thread.sleep(wait)
        val result = request(key)
        lastCall = System.currentTimeMillis()
        if (result != null) {
            cache[key] = lastCall to result
            failedAt.remove(key)
        } else {
            failedAt[key] = lastCall
        }
        result
    }

    private fun request(url: String): Info? = try {
        val api = "$BASE/api/?hd=1&url=" + URLEncoder.encode(url, "UTF-8")
        val c = URL(api).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        c.setRequestProperty("User-Agent", UA)
        val code = c.responseCode
        val body = (if (code in 200..299) c.inputStream else c.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        c.disconnect()
        if (code !in 200..299) {
            lastError = "tikwm: HTTP $code"
            null
        } else {
            val o = JSONObject(body)
            val rc = o.optInt("code", -1)
            if (rc != 0) {
                lastError = "tikwm: code=$rc msg=${o.optString("msg")}"
                null
            } else {
                val d = o.getJSONObject("data")
                lastError = null
                Info(
                    title = d.optString("title"),
                    author = d.optJSONObject("author")?.optString("nickname").orEmpty(),
                    cover = abs(d.optString("cover")),
                    durationSec = d.optLong("duration"),
                    video = abs(d.optString("play")),
                    videoHd = abs(d.optString("hdplay")),
                    music = abs(d.optString("music")),
                    images = d.optJSONArray("images")?.let { a ->
                        (0 until a.length()).mapNotNull { abs(a.optString(it)) }
                    } ?: emptyList()
                )
            }
        }
    } catch (e: Exception) {
        lastError = "tikwm: ${e.javaClass.simpleName}: ${e.message}"
        null
    }

    private fun abs(u: String): String? = when {
        u.isBlank() -> null
        u.startsWith("/") -> BASE + u
        else -> u
    }
}
