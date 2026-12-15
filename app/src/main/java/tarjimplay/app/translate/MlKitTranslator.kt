package tarjimplay.app.translate

import tarjimplay.app.AppLog
import android.content.Context
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "Translator"

/**
 * On-device English → Arabic translation using ML Kit.
 * Downloads the model on first use (~30 MB). After download it works offline.
 */
class MlKitTranslator(context: Context) : Translator {

    private val options = TranslatorOptions.Builder()
        .setSourceLanguage(TranslateLanguage.ENGLISH)
        .setTargetLanguage(TranslateLanguage.ARABIC)
        .build()

    private val translator = Translation.getClient(options)
    private val ready = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)

    /** False until the Arabic model has been downloaded (first run only). */
    val isReady: Boolean get() = ready.get()

    init {
        val conditions = DownloadConditions.Builder().build()
        translator.downloadModelIfNeeded(conditions)
            .addOnSuccessListener {
                ready.set(true)
                AppLog.i(TAG, "Translation model ready")
            }
            .addOnFailureListener { e -> AppLog.e(TAG, "Model download failed", e) }
    }

    override fun translate(text: String, onResult: (String?) -> Unit) {
        if (!ready.get() || closed.get()) { onResult(null); return }
        translator.translate(text)
            .addOnSuccessListener { onResult(it) }
            .addOnFailureListener { onResult(null) }
    }

    override fun close() {
        closed.set(true)
        translator.close()
    }
}
