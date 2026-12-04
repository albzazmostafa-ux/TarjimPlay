package tarjimplay.app.ocr

import android.graphics.Bitmap
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

private const val TAG = "OcrEngine"

/** On-device text recognition using the ML Kit models bundled in assets/. */
class MlKitOcrEngine : OcrEngine {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    override fun recognize(bitmap: Bitmap, onLines: (List<String>) -> Unit) {
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { result ->
                val lines = result.textBlocks
                    .flatMap { it.lines }
                    .mapNotNull { it.text.trim().takeIf { t -> t.length > 2 } }
                if (lines.isNotEmpty()) onLines(lines)
            }
            .addOnFailureListener { e -> Log.e(TAG, "OCR failed", e) }
    }

    override fun close() = recognizer.close()
}
