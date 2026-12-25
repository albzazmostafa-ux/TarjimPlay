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
    private var ocrLogged = 0
    private var ocrEmptyLogged = 0

    override fun recognize(bitmap: Bitmap, onLines: (List<String>) -> Unit) {
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { result ->
                val lines = result.textBlocks
                    .flatMap { it.lines }
                    .map { it.text.trim() }
                    .filter { it.length > 2 }
                if (lines.isEmpty() && ocrEmptyLogged < 10) {
                    ocrEmptyLogged++
                    AppLog.i(TAG, "OCR: no text found in this frame")
                }
                if (lines.isNotEmpty() && ocrLogged < 40) {
                    ocrLogged++
                    AppLog.i(TAG, "OCR read ${lines.size} line(s): " + lines.take(2).joinToString(" | ") { it.take(60) })
                }
                onLines(lines)
            }
            .addOnFailureListener { e ->
                AppLog.e(TAG, "OCR failed", e)
                onLines(emptyList())
            }
    }

    override fun close() = recognizer.close()
}
