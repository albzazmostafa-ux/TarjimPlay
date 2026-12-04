package tarjimplay.app.translate

import android.content.Context
import android.util.Log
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

    init {
        val conditions = DownloadConditions.Builder().build()
        translator.downloadModelIfNeeded(conditions)
            .addOnSuccessListener {
                ready.set(true)
                Log.i(TAG, "Translation model ready")
            }
            .addOnFailureListener { e -> Log.e(TAG, "Model download failed", e) }
    }

    override fun translate(text: String, onResult: (String?) -> Unit) {
        if (!ready.get()) { onResult(null); return }
        translator.translate(text)
            .addOnSuccessListener { onResult(it) }
            .addOnFailureListener { onResult(null) }
    }

    override fun close() = translator.close()
}
