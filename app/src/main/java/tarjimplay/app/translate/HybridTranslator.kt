package tarjimplay.app.translate

import android.text.Html
import android.util.Log
import org.json.JSONArray
import tarjimplay.app.AppLog
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Reference-style translation chain: Google GTX endpoints first, then the bundled
 * on-device ML Kit English → Arabic model when the network endpoints fail.
 * Network calls are isolated from the OCR callback thread.
 */
class HybridTranslator(context: android.content.Context) : Translator {
    private val fallback = MlKitTranslator(context)
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "GtxTranslation").apply { isDaemon = true }
    }
    private val closed = AtomicBoolean(false)

    val isReady: Boolean get() = fallback.isReady

    override fun translate(text: String, onResult: (String?) -> Unit) {
        if (text.isBlank() || closed.get()) {
            onResult(null)
            return
        }
        executor.execute {
            if (closed.get()) {
                onResult(null)
                return@execute
            }
            val online = try { translateGtx(text) } catch (error: Throwable) {
                AppLog.e(TAG, "Google GTX translation failed", error)
                null
            }
            if (!online.isNullOrBlank()) {
                if (!closed.get()) onResult(online)
                return@execute
            }
            fallback.translate(text) { translated ->
                if (!closed.get()) onResult(translated)
            }
        }
    }

    private fun translateGtx(text: String): String? {
        val query = URLEncoder.encode(text.trim(), "UTF-8")
        val endpoints = listOf(
            "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=ar&dt=t&q=$query",
            "https://translate.googleapis.com/translate_a/single?client=dict-chrome-ex&sl=en&tl=ar&dt=t&q=$query",
            "https://clients5.google.com/translate_a/t?client=dict-chrome-ex&sl=en&tl=ar&q=$query"
        )
        for (endpoint in endpoints) {
            val connection = URL(endpoint).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 2500
                connection.readTimeout = 3500
                connection.setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36"
                )
                if (connection.responseCode != HttpURLConnection.HTTP_OK) continue
                val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val parsed = parseResponse(body)
                if (!parsed.isNullOrBlank()) return parsed
            } catch (error: Exception) {
                AppLog.e(TAG, "GTX endpoint unavailable", error)
            } finally {
                connection.disconnect()
            }
        }
        return null
    }

    private fun parseResponse(json: String): String? {
        val root = JSONArray(json)
        val sentences = root.optJSONArray(0)
        val result = if (sentences != null) {
            buildString {
                for (i in 0 until sentences.length()) {
                    val part = sentences.optJSONArray(i)?.optString(0, "").orEmpty()
                    if (part.isNotEmpty() && part != "null") append(part)
                }
            }.trim()
        } else {
            (root.opt(0) as? String)?.trim().orEmpty()
        }
        if (result.isBlank()) return null
        @Suppress("DEPRECATION")
        return Html.fromHtml(result, Html.FROM_HTML_MODE_LEGACY).toString().trim()
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        executor.shutdownNow()
        fallback.close()
    }

    companion object { private const val TAG = "HybridTranslator" }
}
