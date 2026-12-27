package tarjimplay.app.translate

import android.content.Context
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import tarjimplay.app.AppLog
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "Translator"

/**
 * On-device English → Arabic translation using ML Kit.
 *
 * Requests received while the language model is downloading are retained and translated
 * after the download completes. The previous implementation returned null immediately
 * while the model was not ready, which silently discarded the first (and often only) line.
 */
class MlKitTranslator(context: Context) : Translator {

    private data class Request(
        val text: String,
        val callback: (String?) -> Unit,
    )

    private val translator = Translation.getClient(
        TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.ARABIC)
            .build()
    )

    private val lock = Any()
    private val ready = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val downloading = AtomicBoolean(false)
    private val pending = ArrayDeque<Request>()
    private val maxPendingRequests = 12

    val isReady: Boolean get() = ready.get()

    init {
        downloadModel()
    }

    override fun translate(text: String, onResult: (String?) -> Unit) {
        if (text.isBlank()) {
            onResult(null)
            return
        }
        if (closed.get()) {
            onResult(null)
            return
        }

        if (ready.get()) {
            translateNow(text, onResult)
            return
        }

        var translateImmediately = false
        synchronized(lock) {
            if (closed.get()) {
                onResult(null)
                return
            }
            // Re-check under the queue lock to avoid losing a request if the model
            // finishes downloading between the first readiness check and queue insertion.
            if (ready.get()) {
                translateImmediately = true
            } else {
                // Keep the newest occurrence of a line only; OCR may repeat the same line.
                val iterator = pending.iterator()
                while (iterator.hasNext()) {
                    if (iterator.next().text == text) iterator.remove()
                }
                if (pending.size >= maxPendingRequests) pending.removeFirst()
                pending.addLast(Request(text, onResult))
            }
        }
        if (translateImmediately) translateNow(text, onResult) else downloadModel()
    }

    private fun downloadModel() {
        if (closed.get() || ready.get() || !downloading.compareAndSet(false, true)) return

        AppLog.i(TAG, "Starting English/Arabic model download")
        translator.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener {
                downloading.set(false)
                if (closed.get()) return@addOnSuccessListener
                ready.set(true)
                AppLog.i(TAG, "Translation model ready")
                drainPending()
            }
            .addOnFailureListener { error ->
                downloading.set(false)
                AppLog.e(TAG, "Translation model download failed", error)
                // Do not leave the first subtitle waiting forever when model download fails.
                // Complete queued requests as failures; the next OCR line may retry download.
                val failed = synchronized(lock) {
                    buildList {
                        while (pending.isNotEmpty()) add(pending.removeFirst())
                    }
                }
                failed.forEach { request ->
                    try { request.callback(null) } catch (callbackError: Throwable) {
                        AppLog.e(TAG, "Queued translation failure callback threw", callbackError)
                    }
                }
            }
    }

    private fun drainPending() {
        val requests = synchronized(lock) {
            if (closed.get()) {
                pending.clear()
                emptyList()
            } else {
                buildList {
                    while (pending.isNotEmpty()) add(pending.removeFirst())
                }
            }
        }
        requests.forEach { request ->
            translateNow(request.text, request.callback)
        }
    }

    private fun translateNow(text: String, onResult: (String?) -> Unit) {
        if (closed.get()) {
            onResult(null)
            return
        }
        translator.translate(text)
            .addOnSuccessListener { translated ->
                if (!closed.get()) {
                    AppLog.i(TAG, "Translated ${text.length} characters")
                    onResult(translated)
                } else {
                    onResult(null)
                }
            }
            .addOnFailureListener { error ->
                AppLog.e(TAG, "Translation failed", error)
                onResult(null)
            }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        synchronized(lock) { pending.clear() }
        try {
            translator.close()
        } catch (error: Throwable) {
            AppLog.e(TAG, "translator.close() failed", error)
        }
    }
}
