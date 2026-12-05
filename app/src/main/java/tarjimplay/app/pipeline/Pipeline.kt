package tarjimplay.app.pipeline

import android.graphics.Bitmap
import tarjimplay.app.ocr.OcrEngine
import tarjimplay.app.translate.Translator
import tarjimplay.core.Roi
import tarjimplay.core.StableTextGate
import tarjimplay.core.SubtitleScheduler
import tarjimplay.core.TranslationMemory
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Sampled frame -> OCR -> repeat filter -> translation memory or translator -> subtitle.
 * Decisions about repeats and timing live in :core and are unit-tested there.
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
) {
    private val busy = AtomicBoolean(false)

    /** Frames that arrive while the previous one is still being read are skipped. */
    fun processFrame(bitmap: Bitmap, nowMs: Long) {
        if (!busy.compareAndSet(false, true)) return
        val input = cropped(bitmap)
        ocr.recognize(input) { lines ->
            try {
                onRecognized(lines)
                for (line in lines) {
                    if (gate == null || gate.offer(line, nowMs)) handleLine(line, nowMs)
                }
            } finally {
                busy.set(false)
            }
        }
    }

    /** Keeps only the subtitle area, when one is configured. */
    private fun cropped(source: Bitmap): Bitmap {
        val area = roi ?: return source
        val p = area.toPixels(source.width, source.height)
        return Bitmap.createBitmap(source, p[0], p[1], p[2], p[3])
    }

    fun close() {
        ocr.close()
        translator.close()
    }

    private fun handleLine(line: String, nowMs: Long) {
        if (!scheduler.offer(line, nowMs)) return
        val known = memory.fuzzyLookup(line, 0.85)
        if (known.isPresent) {
            show(known.get())
            return
        }
        translator.translate(line) { translated ->
            if (translated != null) {
                memory.put(line, translated)
                show(translated)
            }
        }
    }
}
