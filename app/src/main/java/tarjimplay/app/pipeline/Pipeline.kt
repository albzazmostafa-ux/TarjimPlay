package tarjimplay.app.pipeline

import android.graphics.Bitmap
import tarjimplay.app.ocr.OcrEngine
import tarjimplay.app.remoteplay.FrameListener
import tarjimplay.app.remoteplay.FrameSource
import tarjimplay.app.translate.Translator
import tarjimplay.core.SubtitleScheduler
import tarjimplay.core.TranslationMemory

/**
 * Connects frames → OCR → translation memory / translator → subtitle scheduler → display.
 * Pure wiring. Decisions about repeats and timing live in :core and are unit-tested there.
 */
class Pipeline(
    private val source: FrameSource,
    private val ocr: OcrEngine,
    private val memory: TranslationMemory,
    private val translator: Translator,
    private val scheduler: SubtitleScheduler,
    private val show: (String) -> Unit,
) {
    fun start() {
        source.start(object : FrameListener {
            override fun onFrame(bitmap: Bitmap, timestampMs: Long) {
                ocr.recognize(bitmap) { lines ->
                    for (line in lines) handleLine(line, timestampMs)
                }
            }
        })
    }

    fun stop() {
        source.stop()
        ocr.close()
        translator.close()
    }

    private fun handleLine(line: String, timestampMs: Long) {
        if (!scheduler.offer(line, timestampMs)) return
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
