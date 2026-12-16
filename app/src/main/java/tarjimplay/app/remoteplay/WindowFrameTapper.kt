package tarjimplay.app.remoteplay

import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.Window
import tarjimplay.app.AppLog
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captures the composed activity window (including a TV-input video surface when the
 * Android TV implementation permits PixelCopy window capture). The callback owns bitmap.
 * Protected/secure HDMI surfaces may still be returned black by the platform.
 */
class WindowFrameTapper(
    private val window: Window,
    private val intervalMs: Long = 700L,
    private val outputWidth: Int = 1280,
    private val onFrame: (Bitmap) -> Unit,
) {
    private val thread = HandlerThread("HdmiFrameTapper").also { it.start() }
    private val handler = Handler(thread.looper)
    private val running = AtomicBoolean(false)
    private var inFlight = false
    private var failures = 0

    private val tick = object : Runnable {
        override fun run() {
            if (!running.get() || inFlight) return
            val decor = window.decorView
            val width = decor.width
            val height = decor.height
            if (width <= 0 || height <= 0) {
                schedule()
                return
            }
            val outHeight = (outputWidth.toLong() * height / width).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(outputWidth, outHeight, Bitmap.Config.ARGB_8888)
            inFlight = true
            try {
                PixelCopy.request(window, bitmap, { result ->
                    inFlight = false
                    if (!running.get()) {
                        bitmap.recycle()
                    } else if (result == PixelCopy.SUCCESS) {
                        failures = 0
                        try { onFrame(bitmap) } catch (error: Throwable) {
                            if (!bitmap.isRecycled) bitmap.recycle()
                            AppLog.e("HdmiFrameTapper", "Frame callback failed", error)
                        }
                    } else {
                        bitmap.recycle()
                        failures++
                        if (failures <= 5 || failures % 50 == 0)
                            AppLog.e("HdmiFrameTapper", "PixelCopy(window) result=$result failures=$failures")
                    }
                    schedule()
                }, handler)
            } catch (error: Throwable) {
                inFlight = false
                bitmap.recycle()
                failures++
                if (failures <= 5) AppLog.e("HdmiFrameTapper", "PixelCopy(window) request failed", error)
                schedule()
            }
        }
    }

    private fun schedule() {
        if (running.get()) handler.postDelayed(tick, intervalMs)
    }

    fun start() {
        if (running.compareAndSet(false, true)) handler.post(tick)
    }

    fun stop() {
        running.set(false)
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
    }
}
