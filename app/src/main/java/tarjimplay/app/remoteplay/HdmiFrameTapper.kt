package tarjimplay.app.remoteplay

import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.View
import tarjimplay.app.AppLog
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "HdmiFrameTapper"

/**
 * Samples the picture shown in a [TvView] for OCR, the same way [FrameTapper] already samples
 * the Remote Play SurfaceView — periodic PixelCopy requests, never a continuous capture. This is
 * a separate small class rather than a change to [FrameTapper] itself, because PixelCopy's
 * SurfaceView-specific overload (used for the proven Remote Play path) and its general-View
 * overload (needed for TvView, which is not a SurfaceView) are different calls; keeping them
 * apart avoids any risk to the already-working Remote Play capture path.
 *
 * Whether TvView's displayed content can actually be read back this way is the one part of the
 * HDMI feature that could not be confirmed without a real device: if this TV's hardware
 * composites the HDMI passthrough picture on a layer PixelCopy cannot see, every copy will fail
 * and [onFailure] will be called instead of frames arriving — see docs/FIXES_v1.9.md.
 */
class HdmiFrameTapper(
    private val view: View,
    private val intervalMs: Long,
    private val onFrame: (Bitmap) -> Unit,
    private val onFailure: (Int) -> Unit = {},
) {
    private val thread = HandlerThread("HdmiFrameTapper").also { it.start() }
    private val handler = Handler(thread.looper)
    private val running = AtomicBoolean(false)
    private var consecutiveFailures = 0

    private val tick = object : Runnable {
        override fun run() {
            if (!running.get()) return
            requestCopy()
            if (running.get()) handler.postDelayed(this, intervalMs)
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

    private fun requestCopy() {
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(view, bitmap, { result ->
                if (result == PixelCopy.SUCCESS) {
                    consecutiveFailures = 0
                    onFrame(bitmap)
                } else {
                    if (!bitmap.isRecycled) bitmap.recycle()
                    consecutiveFailures++
                    if (consecutiveFailures <= 3) AppLog.e(TAG, "PixelCopy failed, code $result")
                    onFailure(result)
                }
            }, handler)
        } catch (e: Throwable) {
            if (!bitmap.isRecycled) bitmap.recycle()
            AppLog.e(TAG, "PixelCopy.request() threw", e)
            onFailure(-1)
        }
    }
}
