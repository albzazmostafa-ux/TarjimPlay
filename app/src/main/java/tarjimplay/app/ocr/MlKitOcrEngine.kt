package tarjimplay.app.ocr

import tarjimplay.app.AppLog
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

private const val TAG = "OcrEngine"

/** On-device text recognition (Latin script). The callback is always called, with an empty list if nothing was read. */
class MlKitOcrEngine : OcrEngine {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    override fun recognize(bitmap: Bitmap, onLines: (List<String>) -> Unit) {
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { result ->
                val lines = result.textBlocks
                    .flatMap { it.lines }
                    .map { it.text.trim() }
                    .filter { it.length > 2 }
                onLines(lines)
            }
            .addOnFailureListener { e ->
                AppLog.e(TAG, "OCR failed", e)
                onLines(emptyList())
            }
    }

    override fun close() = recognizer.close()
}
