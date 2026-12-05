package tarjimplay.app.remoteplay

import tarjimplay.app.AppLog
import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.SurfaceView
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "FrameTapper"

/**
 * Copies the picture shown on the SurfaceView a few times per second, so OCR can read it.
 * Each copy is a new bitmap, so the receiver may keep it.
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
    private var copies = 0
    private var failures = 0

    private val tick = object : Runnable {
        override fun run() {
            if (!running.get()) return
            if (!requestCopy()) schedule()
        }
    }

    fun start() {
        if (running.compareAndSet(false, true)) handler.post(tick)
    }

    fun stop() {
        running.set(false)
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
    }

    private fun schedule() {
        if (running.get()) handler.postDelayed(tick, intervalMs)
    }

    /** Returns true when a copy was requested; its callback then schedules the next tick. */
    private fun requestCopy(): Boolean {
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0 || !view.holder.surface.isValid) return false
        val outHeight = (outputWidth.toLong() * h / w).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(outputWidth, outHeight, Bitmap.Config.ARGB_8888)
        return try {
            PixelCopy.request(view, bitmap, { result ->
                if (result == PixelCopy.SUCCESS) {
                    if (copies++ == 0) AppLog.i(TAG, "first frame copied: " + bitmap.width + "x" + bitmap.height)
                    onFrame(bitmap)
                } else if (failures++ < 3) {
                    AppLog.e(TAG, "PixelCopy failed, code $result")
                }
                schedule()
            }, handler)
            true
        } catch (e: IllegalArgumentException) {
            AppLog.e(TAG, "PixelCopy not possible now", e)
            false
        }
    }
}
