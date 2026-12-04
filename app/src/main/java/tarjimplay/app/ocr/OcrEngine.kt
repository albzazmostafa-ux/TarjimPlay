package tarjimplay.app.ocr

import android.graphics.Bitmap

/** Recognizes text lines in a frame. Implementations run fully on-device. */
interface OcrEngine {
    fun recognize(bitmap: Bitmap, onLines: (List<String>) -> Unit)
    fun close()
}
