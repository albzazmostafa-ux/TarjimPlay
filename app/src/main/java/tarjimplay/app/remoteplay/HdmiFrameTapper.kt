package tarjimplay.app.remoteplay

import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.View
import android.view.Window
import tarjimplay.app.AppLog
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "HdmiFrameTapper"

/**
 * Samples the picture shown in a [TvView] for OCR, the same way [FrameTapper] already samples
 * the Remote Play SurfaceView — periodic PixelCopy requests, never a continuous capture.
 *
 * PixelCopy has no overload that takes a plain [View] (confirmed by a real build failure:
 * only SurfaceView, Surface, and Window are accepted), and TvView is none of those, so this
 * copies the whole [Window] instead. That also means the subtitle box, on the rare sampling
 * tick where it happens to be visible, is captured along with the picture. This is left as-is
 * rather than hidden around every capture: the OCR engine only recognizes Latin-script text
 * (see docs/FIXES_v1.9.md), so Arabic subtitle text drawn on screen is not something it would
 * read back as a line in the first place, which keeps the realistic impact small. Revisit this
 * if testing on a real TV shows otherwise.
 *
 * Whether TvView's displayed content can actually be read back this way at all is the one part
 * of the HDMI feature that could not be confirmed without a real device: if this TV's hardware
 * composites the HDMI passthrough picture on a layer PixelCopy cannot see, every copy will fail
 * and [onFailure] will be called instead of frames arriving — see docs/FIXES_v1.9.md.
 */
class HdmiFrameTapper(
    private val sourceView: View,
    private val window: Window,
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
        val w = sourceView.width
        val h = sourceView.height
        if (w <= 0 || h <= 0) return
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(window, bitmap, { result ->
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
