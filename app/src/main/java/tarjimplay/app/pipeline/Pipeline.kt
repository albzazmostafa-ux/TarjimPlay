package tarjimplay.app.pipeline

import android.graphics.Bitmap
import tarjimplay.app.AppLog
import tarjimplay.app.ocr.OcrEngine
import tarjimplay.app.translate.Translator
import tarjimplay.core.Roi
import tarjimplay.core.StableTextGate
import tarjimplay.core.SubtitleScheduler
import tarjimplay.core.TranslationMemory
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "Pipeline"

/**
 * Frame → ROI crop → OCR → stability gate → translation memory or translator → subtitle.
 *
 * Memory contract:
 * - [processFrame] takes full ownership of the [Bitmap] it is given: the bitmap (and the
 *   ROI crop, if one was made) is always recycled by this class — on the dropped-frame
 *   path, on the OCR-failure path, and on the normal completion path. The caller must not
 *   touch the bitmap again after calling [processFrame].
 * - If OCR or translation is in progress when [close] is called, the last in-flight
 *   [onRecognized] or [show] callback may still fire once after [close] returns. Callers
 *   that care (e.g. GameActivity) must guard against that in their UI callbacks.
 */
class Pipeline(
    private val ocr: OcrEngine,
    private val memory: TranslationMemory,
    private val translator: Translator,
    private val scheduler: SubtitleScheduler,
    private val roi: Roi?,
    private val gate: StableTextGate?,
    private val show: (String) -> Unit,
    private val onRecognized: (List<String>) -> Unit = {},
    private val onTranslationFailed: (String) -> Unit = {},
) {
    private val busy = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private var framesIn = 0
    private var framesSkipped = 0

    /**
     * Submits a frame for processing and takes ownership of it (see class doc).
     * If a frame is already being processed, this one is dropped (not queued) so the
     * pipeline never accumulates backlog — but it is still recycled, never leaked.
     */
    fun processFrame(bitmap: Bitmap, nowMs: Long) {
        if (closed.get()) {
            recycle(bitmap)
            return
        }
        if (!busy.compareAndSet(false, true)) {
            framesSkipped++
            recycle(bitmap)
            return
        }
        framesIn++

        val crop = roi(bitmap)
        ocr.recognize(crop) { lines ->
            try {
                if (closed.get()) return@recognize
                if (lines.isNotEmpty()) onRecognized(lines)
                for (line in lines) {
                    val stable = gate == null || gate.offer(line, nowMs)
                    AppLog.i(TAG, "OCR line candidate chars=${line.length}; stable=$stable")
                    if (stable) handleLine(line, nowMs)
                }
            } finally {
                // Recycle the crop (if it is a separate allocation) and always the source —
                // this call is the last place in the app that holds either reference.
                if (crop !== bitmap) recycle(crop)
                recycle(bitmap)
                busy.set(false)
            }
        }
    }

    private fun recycle(bitmap: Bitmap) {
        if (!bitmap.isRecycled) bitmap.recycle()
    }

    fun close() {
        closed.set(true)
        AppLog.i(TAG, "closing. frames in=$framesIn, skipped=$framesSkipped")
        try { ocr.close() } catch (e: Throwable) { AppLog.e(TAG, "ocr.close() threw", e) }
        try { translator.close() } catch (e: Throwable) { AppLog.e(TAG, "translator.close() threw", e) }
    }

    // --------------- private helpers ---------------

    private fun roi(source: Bitmap): Bitmap {
        val area = roi ?: return source
        if (source.isRecycled) return source
        val p = area.toPixels(source.width, source.height)
        return Bitmap.createBitmap(source, p[0], p[1], p[2], p[3])
    }

    private fun handleLine(line: String, nowMs: Long) {
        if (!scheduler.offer(line, nowMs)) return
        val known = memory.fuzzyLookup(line, 0.85)
        if (known.isPresent) {
            AppLog.i(TAG, "Translation memory hit for OCR line chars=${line.length}")
            show(known.get())
            return
        }
        AppLog.i(TAG, "Submitting OCR line to translator: ${line.take(160)}")
        translator.translate(line) { translated ->
            if (!closed.get()) {
                if (!translated.isNullOrBlank()) {
                    memory.put(line, translated)
                    AppLog.i(TAG, "Translation completed for OCR line chars=${line.length}")
                    show(translated)
                } else {
                    AppLog.e(TAG, "Translation returned null/blank for OCR line: ${line.take(160)}")
                    onTranslationFailed(line)
                }
            }
        }
    }
}
