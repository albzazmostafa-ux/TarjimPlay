package tarjimplay.app.remoteplay

import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.Window
import tarjimplay.app.AppLog
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Samples the composed Activity window. This is the only public capture path available
 * to this TvView-based HDMI screen; some TV firmware may keep HDMI video in a protected
 * Surface and return black pixels even while the video is visible to the viewer.
 * The callback owns every bitmap passed to it.
 */
class WindowFrameTapper(
    private val window: Window,
    private val intervalMs: Long = 700L,
    private val outputWidth: Int = 1280,
    private val onFrame: (Bitmap) -> Unit,
    private val onCaptureStatus: (String, String) -> Unit = { _, _ -> },
) {
    private val thread = HandlerThread("HdmiFrameTapper").also { it.start() }
    private val handler = Handler(thread.looper)
    private val running = AtomicBoolean(false)
    private var inFlight = false
    private var failures = 0
    private var captured = 0L
    private var blackFrames = 0L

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
            val bitmap = try {
                Bitmap.createBitmap(outputWidth, outHeight, Bitmap.Config.ARGB_8888)
            } catch (error: Throwable) {
                AppLog.e(TAG, "Could not allocate HDMI frame bitmap", error)
                schedule()
                return
            }
            inFlight = true
            try {
                PixelCopy.request(window, bitmap, { result ->
                    inFlight = false
                    if (!running.get()) {
                        bitmap.recycle()
                    } else if (result == PixelCopy.SUCCESS) {
                        failures = 0
                        captured++
                        val stats = sampleLuma(bitmap)
                        if (stats.second < 12 && stats.first < 3.0) {
                            blackFrames++
                            if (blackFrames == 1L) {
                                onCaptureStatus("FAIL", "نجح PixelCopy في تنفيذ الطلب، لكن الإطار أسود تقريباً؛ غالباً طبقة HDMI غير متاحة للالتقاط.")
                            }
                            if (blackFrames <= 5 || blackFrames % 20L == 0L) {
                                AppLog.e(TAG, "PixelCopy succeeded but frame is effectively black: " +
                                    "meanLuma=${"%.1f".format(stats.first)} maxLuma=${stats.second} " +
                                    "captured=$captured black=$blackFrames. HDMI surface may be protected.")
                            }
                            bitmap.recycle()
                        } else {
                            if (captured == 1L) {
                                onCaptureStatus("WARN", "وصل إطار غير أسود عبر PixelCopy، لكن لم يثبت أنه من PS5. يلزم التحقق من محتوى اللعبة قبل اعتبار الالتقاط ناجحاً.")
                            }
                            if (captured == 1L || captured % 30L == 0L) {
                                AppLog.i(TAG, "HDMI frame captured: ${bitmap.width}x${bitmap.height}, " +
                                    "meanLuma=${"%.1f".format(stats.first)}, maxLuma=${stats.second}, " +
                                    "black=$blackFrames/$captured")
                            }
                            try { onFrame(bitmap) } catch (error: Throwable) {
                                if (!bitmap.isRecycled) bitmap.recycle()
                                AppLog.e(TAG, "Frame callback failed", error)
                            }
                        }
                    } else {
                        bitmap.recycle()
                        failures++
                        if (failures == 1) {
                            onCaptureStatus("FAIL", "رفض PixelCopy طلب الالتقاط: result=$result")
                        }
                        if (failures <= 5 || failures % 20 == 0)
                            AppLog.e(TAG, "PixelCopy(window) result=$result failures=$failures")
                    }
                    schedule()
                }, handler)
            } catch (error: Throwable) {
                inFlight = false
                bitmap.recycle()
                failures++
                if (failures == 1) {
                    onCaptureStatus("FAIL", "تعذر إرسال طلب PixelCopy: ${error.javaClass.simpleName}: ${error.message}")
                }
                if (failures <= 5) AppLog.e(TAG, "PixelCopy(window) request failed", error)
                schedule()
            }
        }
    }

    /** Returns average and maximum sampled luma; samples are diagnostic, not image processing. */
    private fun sampleLuma(bitmap: Bitmap): Pair<Double, Int> {
        var sum = 0L
        var max = 0
        var count = 0
        val xs = 8
        val ys = 5
        for (yi in 0 until ys) {
            val y = ((yi + 0.5) * bitmap.height / ys).toInt().coerceIn(0, bitmap.height - 1)
            for (xi in 0 until xs) {
                val x = ((xi + 0.5) * bitmap.width / xs).toInt().coerceIn(0, bitmap.width - 1)
                val c = bitmap.getPixel(x, y)
                val r = (c shr 16) and 0xff
                val g = (c shr 8) and 0xff
                val b = c and 0xff
                val luma = (299 * r + 587 * g + 114 * b) / 1000
                sum += luma
                if (luma > max) max = luma
                count++
            }
        }
        return Pair(if (count == 0) 0.0 else sum.toDouble() / count, max)
    }

    private fun schedule() {
        if (running.get()) handler.postDelayed(tick, intervalMs)
    }

    fun start() {
        if (running.compareAndSet(false, true)) {
            AppLog.i(TAG, "Starting HDMI window capture: interval=${intervalMs}ms width=$outputWidth")
            handler.post(tick)
        }
    }

    fun stop() {
        running.set(false)
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
        AppLog.i(TAG, "Stopped HDMI capture: captured=$captured black=$blackFrames pixelCopyErrors=$failures")
    }

    companion object { private const val TAG = "HdmiFrameTapper" }
}
