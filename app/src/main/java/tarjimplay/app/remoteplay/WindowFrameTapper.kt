package tarjimplay.app.remoteplay

import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.Window
import tarjimplay.app.AppLog
import java.util.concurrent.atomic.AtomicBoolean

/**
 * HDMI frame capture for Android TV. Try the actual SurfaceView used by TvView first;
 * some TV vendors expose the video surface to PixelCopy even when window capture misses it.
 * If that fails or returns a black frame, try the composed activity window as a fallback.
 * Secure/protected HDMI surfaces can still be blocked by Android/the TV vendor.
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
    private var successfulFrames = 0
    private var surfaceView: SurfaceView? = null

    private val tick = object : Runnable {
        override fun run() {
            if (!running.get() || inFlight) return
            val decor = window.decorView
            val width = decor.width
            val height = decor.height
            if (width <= 0 || height <= 0) { schedule(); return }
            if (surfaceView == null || surfaceView?.width == 0 || surfaceView?.height == 0) {
                surfaceView = findSurfaceView(decor)
            }
            val outHeight = (outputWidth.toLong() * height / width).toInt().coerceAtLeast(1)
            inFlight = true
            val source = surfaceView
            if (source != null && source.width > 0 && source.height > 0) {
                val surfaceBitmap = Bitmap.createBitmap(outputWidth,
                    (outputWidth.toLong() * source.height / source.width).toInt().coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888)
                try {
                    PixelCopy.request(source, surfaceBitmap, { result ->
                        if (!running.get()) { surfaceBitmap.recycle(); finishTick(); return@request }
                        if (result == PixelCopy.SUCCESS && !isMostlyBlack(surfaceBitmap)) {
                            deliver(surfaceBitmap, "SurfaceView")
                        } else {
                            if (result != PixelCopy.SUCCESS) logFailure("PixelCopy(SurfaceView) result=$result")
                            else AppLog.i(TAG, "SurfaceView capture is black; trying window fallback")
                            surfaceBitmap.recycle()
                            captureWindow(outputWidth, outHeight)
                        }
                    }, handler)
                } catch (error: Throwable) {
                    surfaceBitmap.recycle()
                    AppLog.e(TAG, "PixelCopy(SurfaceView) request failed; trying window", error)
                    captureWindow(outputWidth, outHeight)
                }
            } else {
                captureWindow(outputWidth, outHeight)
            }
        }
    }

    private fun captureWindow(width: Int, height: Int) {
        if (!running.get()) { finishTick(); return }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(window, bitmap, { result ->
                if (!running.get()) { bitmap.recycle(); finishTick(); return@request }
                if (result == PixelCopy.SUCCESS && !isMostlyBlack(bitmap)) {
                    deliver(bitmap, "Window")
                } else {
                    if (result != PixelCopy.SUCCESS) logFailure("PixelCopy(window) result=$result")
                    else logFailure("PixelCopy(window) returned mostly black image")
                    bitmap.recycle()
                    finishTick()
                }
            }, handler)
        } catch (error: Throwable) {
            bitmap.recycle()
            logFailure("PixelCopy(window) request failed: ${error.message}")
            finishTick()
        }
    }

    private fun deliver(bitmap: Bitmap, source: String) {
        failures = 0
        successfulFrames++
        if (successfulFrames == 1 || successfulFrames % 30 == 0) {
            AppLog.i(TAG, "captured frames=$successfulFrames source=$source size=${bitmap.width}x${bitmap.height}")
        }
        try { onFrame(bitmap) } catch (error: Throwable) {
            if (!bitmap.isRecycled) bitmap.recycle()
            AppLog.e(TAG, "Frame callback failed", error)
        }
        finishTick()
    }

    private fun isMostlyBlack(bitmap: Bitmap): Boolean {
        if (bitmap.width < 2 || bitmap.height < 2) return true
        val xs = intArrayOf(bitmap.width / 4, bitmap.width / 2, bitmap.width * 3 / 4)
        val ys = intArrayOf(bitmap.height / 4, bitmap.height / 2, bitmap.height * 3 / 4)
        var bright = 0
        for (y in ys) for (x in xs) {
            val c = bitmap.getPixel(x, y)
            val luminance = ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 10
            if (luminance > 18) bright++
        }
        return bright <= 1
    }

    private fun findSurfaceView(view: View): SurfaceView? {
        if (view is SurfaceView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) findSurfaceView(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    private fun logFailure(message: String) {
        failures++
        if (failures <= 5 || failures % 30 == 0) AppLog.i(TAG, "$message failures=$failures")
    }

    private fun finishTick() {
        inFlight = false
        schedule()
    }

    private fun schedule() { if (running.get()) handler.postDelayed(tick, intervalMs) }
    fun start() { if (running.compareAndSet(false, true)) handler.post(tick) }
    fun stop() {
        running.set(false)
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
    }

    companion object { private const val TAG = "HdmiFrameTapper" }
}
