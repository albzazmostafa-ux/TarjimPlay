package tarjimplay.app.remoteplay

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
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
 * copies the whole [Window] instead.
 *
 * Fix: a real device log showed every single request failing with
 * "IllegalArgumentException: Window doesn't have a backing surface!" — the exact check AOSP's
 * PixelCopy throws when the window's decor view has no ViewRootImpl attached yet. The previous
 * version issued that request from this class's own background thread; this version makes the
 * request itself from the main thread instead (only the periodic timer stays off it), since the
 * window's attachment state is main-thread-owned and reading it from another thread is the more
 * likely explanation for a request that fails consistently rather than only at startup. This is
 * a real fix attempt grounded in that log, not a guess typed blind — but it is still unverified
 * until tested again on the TV; see docs for the fallback plan if it is not enough on its own.
 */
class HdmiFrameTapper(
    private val sourceView: View,
    private val window: Window,
    private val intervalMs: Long,
    private val onFrame: (Bitmap) -> Unit,
    private val onFailure: (Int) -> Unit = {},
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private var consecutiveFailures = 0
    private var loggedFirstSuccess = false

    private val tick = object : Runnable {
        override fun run() {
            if (!running.get()) return
            requestCopy()
            if (running.get()) mainHandler.postDelayed(this, intervalMs)
        }
    }

    /** Must be called from the main thread (it posts straight onto it either way). */
    fun start() {
        if (running.compareAndSet(false, true)) mainHandler.post(tick)
    }

    fun stop() {
        running.set(false)
        mainHandler.removeCallbacksAndMessages(null)
    }

    private fun requestCopy() {
        val w = sourceView.width
        val h = sourceView.height
        if (w <= 0 || h <= 0) return
        val decorView = window.peekDecorView()
        if (decorView == null || decorView.windowToken == null) {
            // Same precondition PixelCopy itself checks; skipping here avoids throwing at all
            // when the window plainly is not attached yet, instead of logging the same failure
            // every single tick.
            return
        }
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(window, bitmap, { result ->
                if (result == PixelCopy.SUCCESS) {
                    consecutiveFailures = 0
                    if (!loggedFirstSuccess) {
                        loggedFirstSuccess = true
                        AppLog.i(TAG, "first HDMI frame copied successfully: ${bitmap.width}x${bitmap.height}")
                    }
                    onFrame(bitmap)
                } else {
                    if (!bitmap.isRecycled) bitmap.recycle()
                    consecutiveFailures++
                    if (consecutiveFailures <= 3) AppLog.e(TAG, "PixelCopy failed, code $result")
                    onFailure(result)
                }
            }, mainHandler)
        } catch (e: Throwable) {
            if (!bitmap.isRecycled) bitmap.recycle()
            consecutiveFailures++
            if (consecutiveFailures <= 3) AppLog.e(TAG, "PixelCopy.request() threw", e)
            onFailure(-1)
        }
    }
}
