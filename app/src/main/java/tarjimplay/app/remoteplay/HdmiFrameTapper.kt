package tarjimplay.app.remoteplay

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.View
import tarjimplay.app.AppLog
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private const val HDMI_TAPPER_TAG = "HdmiFrameTapper"

/**
 * Samples the HDMI TvView from the Activity window using PixelCopy.
 *
 * The subtitle/status controls are temporarily hidden for the copy so OCR does not read
 * TarjimPlay's own Arabic overlay as if it were game text. The source View remains visible.
 * Android 8.0+ is required for Window PixelCopy. Protected/secure video may still be black;
 * that is a device/content limitation and is reported rather than silently treated as OCR input.
 *
 * Every successful Bitmap is transferred to onFrame, which must take ownership of it.
 */
class HdmiFrameTapper(
    private val activity: Activity,
    private val sourceView: View,
    private val viewsHiddenDuringCopy: List<View>,
    private val intervalMs: Long = 650L,
    private val outputWidth: Int = 1280,
    private val onCopyError: (String) -> Unit = {},
    private val onFrame: (Bitmap) -> Unit,
) {
    private val thread = HandlerThread("HdmiFrameTapper").also { it.start() }
    private val handler = Handler(thread.looper)
    private val main = Handler(activity.mainLooper)
    private val running = AtomicBoolean(false)
    private val copies = AtomicInteger(0)
    private val failures = AtomicInteger(0)

    private val tick = object : Runnable {
        override fun run() {
            if (!running.get()) return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                reportFailure("PixelCopy Window requires Android 8.0+")
                schedule()
                return
            }
            main.post { prepareAndCopy() }
        }
    }

    fun start() {
        if (running.compareAndSet(false, true)) handler.post(tick)
    }

    fun cancel() {
        running.set(false)
        handler.removeCallbacksAndMessages(null)
        main.removeCallbacksAndMessages(null)
    }

    fun stop() {
        cancel()
        thread.quitSafely()
        try { thread.join(2000) } catch (_: InterruptedException) {}
    }

    private fun prepareAndCopy() {
        if (!running.get()) return
        val width = sourceView.width
        val height = sourceView.height
        if (width <= 0 || height <= 0) {
            schedule()
            return
        }
        val location = IntArray(2)
        sourceView.getLocationInWindow(location)
        val rect = Rect(location[0], location[1], location[0] + width, location[1] + height)
        val outHeight = (outputWidth.toLong() * height / width).toInt().coerceAtLeast(1)
        val bitmap = try {
            Bitmap.createBitmap(outputWidth, outHeight, Bitmap.Config.ARGB_8888)
        } catch (e: Throwable) {
            AppLog.e(HDMI_TAPPER_TAG, "Could not allocate frame bitmap", e)
            schedule()
            return
        }

        val oldVisibility = viewsHiddenDuringCopy.map { it.visibility }
        viewsHiddenDuringCopy.forEach { it.visibility = View.INVISIBLE }
        sourceView.rootView.invalidate()

        // Wait for the next traversal so the overlay is absent from the captured window region.
        sourceView.rootView.post {
            if (!running.get()) {
                bitmap.recycle()
                restoreVisibility(oldVisibility)
                return@post
            }
            try {
                PixelCopy.request(activity.window, rect, bitmap, { result ->
                    restoreVisibility(oldVisibility)
                    if (!running.get()) {
                        if (!bitmap.isRecycled) bitmap.recycle()
                        return@request
                    }
                    if (result == PixelCopy.SUCCESS) {
                        val count = copies.incrementAndGet()
                        if (count == 1 || count % 100 == 0) {
                            AppLog.i(HDMI_TAPPER_TAG, "window frame #$count: ${bitmap.width}x${bitmap.height}")
                        }
                        try {
                            onFrame(bitmap)
                        } catch (e: Throwable) {
                            if (!bitmap.isRecycled) bitmap.recycle()
                            AppLog.e(HDMI_TAPPER_TAG, "onFrame failed", e)
                        }
                    } else {
                        if (!bitmap.isRecycled) bitmap.recycle()
                        reportFailure("PixelCopy result=$result")
                    }
                    schedule()
                }, handler)
            } catch (e: Throwable) {
                restoreVisibility(oldVisibility)
                if (!bitmap.isRecycled) bitmap.recycle()
                reportFailure("PixelCopy request failed: ${e.message}")
                schedule()
            }
        }
    }

    private fun restoreVisibility(values: List<Int>) {
        main.post {
            viewsHiddenDuringCopy.forEachIndexed { index, view ->
                view.visibility = values.getOrElse(index) { View.VISIBLE }
            }
        }
    }

    private fun reportFailure(message: String) {
        val n = failures.incrementAndGet()
        if (n <= 5 || n % 50 == 0) AppLog.e(HDMI_TAPPER_TAG, "$message (failure #$n)")
        if (n == 1) main.post { if (running.get()) onCopyError(message) }
    }

    private fun schedule() {
        if (running.get()) handler.postDelayed(tick, intervalMs)
    }
}
