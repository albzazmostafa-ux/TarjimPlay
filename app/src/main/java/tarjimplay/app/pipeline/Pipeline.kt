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
import java.util.concurrent.atomic.AtomicLong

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
) {
    private val busy = AtomicBoolean(false)
    private var translateLogged = 0
    private val closed = AtomicBoolean(false)
    private var framesIn = 0
    private var framesSkipped = 0

    // Bumped each time a translation is requested; a translate() callback only shows its
    // result if it is still the most recently requested one (see handleLine()). This stops an
    // older, slower-to-arrive translation from overwriting a newer one already on screen.
    private val latestSeq = AtomicLong(0)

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

        // roi() and recognize() are wrapped from here, not just the OCR callback: if roi()
        // throws (e.g. on a malformed frame) before the try/finally below even starts, the
        // bitmap was never recycled and busy never reset to false, permanently stalling every
        // frame after it — a real, confirmed way one bad frame could silently freeze subtitles
        // for the rest of the session.
        val crop: Bitmap
        try {
            crop = roi(bitmap)
        } catch (e: Throwable) {
            AppLog.e(TAG, "roi() failed — dropping this frame", e)
            recycle(bitmap)
            busy.set(false)
            return
        }

        try {
            ocr.recognize(crop) { lines ->
                try {
                    if (closed.get()) return@recognize
                    if (lines.isNotEmpty()) onRecognized(lines)
                    for (line in lines) {
                        if (gate == null || gate.offer(line, nowMs)) handleLine(line, nowMs)
                    }
                } finally {
                    // Recycle the crop (if it is a separate allocation) and always the source —
                    // this call is the last place in the app that holds either reference.
                    if (crop !== bitmap) recycle(crop)
                    recycle(bitmap)
                    busy.set(false)
                }
            }
        } catch (e: Throwable) {
            // OcrEngine.recognize() is documented to report failure through its callback, not
            // by throwing — but if it ever did throw synchronously instead, the callback above
            // would never run, so the same cleanup is repeated here defensively.
            AppLog.e(TAG, "ocr.recognize() threw synchronously", e)
            if (crop !== bitmap) recycle(crop)
            recycle(bitmap)
            busy.set(false)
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
            // An instant memory hit is always newer than anything still in flight — bump the
            // sequence so a slower, older translate() result arriving later is discarded below.
            latestSeq.incrementAndGet()
            show(known.get())
            return
        }
        val mySeq = latestSeq.incrementAndGet()
        translator.translate(line) { translated ->
            if (translateLogged < 40) {
                translateLogged++
                AppLog.i(TAG, if (translated == null) "translate returned null for: " + line.take(40) else "translated: " + translated.take(60))
            }
            // Only show this result if no newer request has been issued since — the person's
            // translator (ML Kit) does not guarantee callbacks complete in the order they were
            // requested, so without this check a slower older translation could overwrite a
            // faster newer one already on screen.
            if (translated != null && !closed.get() && mySeq == latestSeq.get()) {
                memory.put(line, translated)
                show(translated)
            }
        }
    }
}
