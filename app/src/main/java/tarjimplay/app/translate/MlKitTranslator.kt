package tarjimplay.app.translate

import tarjimplay.app.AppLog
import android.content.Context
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "Translator"

/**
 * On-device English → Arabic translation using ML Kit.
 * Downloads the model on first use (~30 MB). After download it works offline.
 *
 * Any line recognized while the model is still downloading used to be silently dropped forever
 * (translate() just returned null with no retry). Now the single most recent such line is kept
 * and retried automatically the moment the download finishes — only the latest, matching how
 * the rest of this app drops a backlog rather than queuing every line seen.
 */
class MlKitTranslator(context: Context) : Translator {

    private val options = TranslatorOptions.Builder()
        .setSourceLanguage(TranslateLanguage.ENGLISH)
        .setTargetLanguage(TranslateLanguage.ARABIC)
        .build()

    private val translator = Translation.getClient(options)
    private val ready = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val pendingRetry = AtomicReference<Pair<String, (String?) -> Unit>?>(null)

    /** False until the Arabic model has been downloaded (first run only). */
    val isReady: Boolean get() = ready.get()

    init {
        val conditions = DownloadConditions.Builder().build()
        translator.downloadModelIfNeeded(conditions)
            .addOnSuccessListener {
                ready.set(true)
                AppLog.i(TAG, "Translation model ready")
                pendingRetry.getAndSet(null)?.let { (text, onResult) ->
                    AppLog.i(TAG, "retrying the line that arrived during download")
                    translate(text, onResult)
                }
            }
            .addOnFailureListener { e -> AppLog.e(TAG, "Model download failed", e) }
    }

    override fun translate(text: String, onResult: (String?) -> Unit) {
        if (closed.get()) { onResult(null); return }
        if (!ready.get()) {
            pendingRetry.set(text to onResult)
            return
        }
        translator.translate(text)
            .addOnSuccessListener { onResult(it) }
            .addOnFailureListener { onResult(null) }
    }

    override fun close() {
        closed.set(true)
        pendingRetry.set(null)
        translator.close()
    }
}
