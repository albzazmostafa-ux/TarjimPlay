package tarjimplay.app.remoteplay

import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.SurfaceView
import tarjimplay.app.AppLog
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "FrameTapper"

/**
 * Copies the frame shown on a SurfaceView every [intervalMs] ms for OCR.
 *
 * Memory contract:
 * - Every Bitmap that [onFrame] is called with is a fresh allocation owned by the caller.
 * - On PixelCopy failure or surface loss the Bitmap is recycled here before returning.
 * - [onFrame] must not hold a reference to the Bitmap after it returns; the Pipeline
 *   recycles the ROI crop, and the caller is responsible for the original if it keeps it.
 * - After [stop] returns, [onFrame] will never be called again.
 */
class FrameTapper(
    private val view: SurfaceView,
    private val intervalMs: Long,
    private val outputWidth: Int,
    private val onFrame: (Bitmap) -> Unit,
) {
    private val thread = HandlerThread("FrameTapper").also { it.start() }
    private val handler = Handler(thread.looper)
    private val running = AtomicBoolean(false)
    private val copies = AtomicInteger(0)
    private val failures = AtomicInteger(0)

    private val tick = object : Runnable {
        override fun run() {
            if (!running.get()) return
            if (!requestCopy()) schedule()
        }
    }

    fun start() {
        if (running.compareAndSet(false, true)) handler.post(tick)
    }

    /**
     * Stops frame delivery synchronously from the caller's thread.
     * After this returns, [onFrame] is guaranteed not to be called again.
     */
    fun stop() {
        running.set(false)
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
        // quitSafely drains pending messages; join() ensures the thread has fully exited
        // so the caller can safely release the SurfaceView without a concurrent PixelCopy.
        try { thread.join(2000) } catch (_: InterruptedException) {}
    }

    private fun schedule() {
        if (running.get()) handler.postDelayed(tick, intervalMs)
    }

    private fun requestCopy(): Boolean {
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return false
        val surface = view.holder.surface
        if (!surface.isValid) return false

        val outH = (outputWidth.toLong() * h / w).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(outputWidth, outH, Bitmap.Config.ARGB_8888)

        return try {
            PixelCopy.request(view, bitmap, { result ->
                if (!running.get()) {
                    // Stopped while copy was in flight — discard the frame.
                    bitmap.recycle()
                    return@request
                }
                if (result == PixelCopy.SUCCESS) {
                    val n = copies.incrementAndGet()
                    if (n == 1 || n % 100 == 0)
                        AppLog.i(TAG, "frame #$n: ${bitmap.width}x${bitmap.height}")
                    onFrame(bitmap)
                    // Bitmap ownership passes to onFrame; we do NOT recycle here.
                } else {
                    bitmap.recycle()
                    val n = failures.incrementAndGet()
                    if (n <= 5) AppLog.e(TAG, "PixelCopy result=$result (failure #$n)")
                }
                schedule()
            }, handler)
            true
        } catch (e: IllegalArgumentException) {
            bitmap.recycle()
            if (failures.incrementAndGet() <= 3) AppLog.e(TAG, "PixelCopy rejected", e)
            false
        }
    }
}
