package tarjimplay.app.remoteplay

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.Window
import tarjimplay.app.AppLog
import java.util.concurrent.atomic.AtomicBoolean

enum class HdmiCaptureTarget { TVVIEW_REGION, SURFACE_VIEW, WINDOW }

/** Public-API-only HDMI capture probes. Every delivered bitmap is owned by onFrame. */
class WindowFrameTapper(
    private val window: Window,
    private val tvView: View,
    private val target: HdmiCaptureTarget,
    private val intervalMs: Long = 700L,
    private val outputWidth: Int = 1280,
    private val onFrame: (Bitmap) -> Unit,
) {
    private val thread = HandlerThread("HdmiFrameTapper-$target").also { it.start() }
    private val handler = Handler(thread.looper)
    private val running = AtomicBoolean(false)
    private var inFlight = false
    private var failures = 0
    private var captured = 0L
    private var blackFrames = 0L
    private var surfaceView: SurfaceView? = null

    private val tick = object : Runnable {
        override fun run() {
            if (!running.get() || inFlight) return
            val decor = window.decorView
            val source = when (target) {
                HdmiCaptureTarget.TVVIEW_REGION -> tvView
                HdmiCaptureTarget.SURFACE_VIEW -> {
                    surfaceView ?: findSurfaceView(tvView).also { surfaceView = it }
                }
                HdmiCaptureTarget.WINDOW -> decor
            }
            if (source == null || source.width <= 0 || source.height <= 0) {
                if (failures++ < 5) AppLog.e(TAG, "$target source unavailable (SurfaceView not found or zero size)")
                schedule(); return
            }
            val rect = Rect()
            if (target != HdmiCaptureTarget.WINDOW && !source.getGlobalVisibleRect(rect)) {
                schedule(); return
            }
            if (target == HdmiCaptureTarget.WINDOW) rect.set(0, 0, decor.width, decor.height)
            val outH = (outputWidth.toLong() * rect.height() / rect.width().coerceAtLeast(1)).toInt().coerceAtLeast(1)
            val bitmap = try { Bitmap.createBitmap(outputWidth, outH, Bitmap.Config.ARGB_8888) }
                catch (e: Throwable) { AppLog.e(TAG, "Bitmap allocation failed", e); schedule(); return }
            inFlight = true
            val callback: (Int) -> Unit = { result ->
                inFlight = false
                if (!running.get()) bitmap.recycle()
                else if (result == PixelCopy.SUCCESS) {
                    captured++
                    val luma = sampleLuma(bitmap)
                    if (luma.second < 12 && luma.first < 3.0) {
                        blackFrames++
                        if (blackFrames <= 5 || blackFrames % 20L == 0L)
                            AppLog.e(TAG, "$target PixelCopy SUCCESS but BLACK mean=${"%.1f".format(luma.first)} max=${luma.second} captured=$captured black=$blackFrames; likely protected/excluded surface")
                        bitmap.recycle()
                    } else {
                        failures = 0
                        if (captured == 1L || captured % 30L == 0L)
                            AppLog.i(TAG, "$target REAL FRAME ${bitmap.width}x${bitmap.height} mean=${"%.1f".format(luma.first)} max=${luma.second}")
                        try { onFrame(bitmap) } catch (e: Throwable) { if (!bitmap.isRecycled) bitmap.recycle(); AppLog.e(TAG, "$target frame callback failed", e) }
                    }
                } else {
                    bitmap.recycle(); failures++
                    if (failures <= 8 || failures % 20 == 0) AppLog.e(TAG, "$target PixelCopy error=$result failures=$failures")
                }
                schedule()
            }
            try {
                when (target) {
                    HdmiCaptureTarget.TVVIEW_REGION -> PixelCopy.request(window, rect, bitmap, callback, handler)
                    HdmiCaptureTarget.SURFACE_VIEW -> PixelCopy.request(source as SurfaceView, bitmap, callback, handler)
                    HdmiCaptureTarget.WINDOW -> PixelCopy.request(window, bitmap, callback, handler)
                }
            } catch (e: Throwable) {
                inFlight = false; bitmap.recycle(); failures++
                if (failures <= 5) AppLog.e(TAG, "$target PixelCopy request threw", e)
                schedule()
            }
        }
    }

    private fun findSurfaceView(view: View): SurfaceView? {
        if (view is SurfaceView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findSurfaceView(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun sampleLuma(bitmap: Bitmap): Pair<Double, Int> {
        var sum = 0L; var max = 0; var count = 0
        for (yi in 0 until 5) for (xi in 0 until 8) {
            val c = bitmap.getPixel(((xi + .5) * bitmap.width / 8).toInt().coerceIn(0, bitmap.width - 1), ((yi + .5) * bitmap.height / 5).toInt().coerceIn(0, bitmap.height - 1))
            val y = (299 * ((c shr 16) and 255) + 587 * ((c shr 8) and 255) + 114 * (c and 255)) / 1000
            sum += y; if (y > max) max = y; count++
        }
        return Pair(sum.toDouble() / count, max)
    }

    private fun schedule() { if (running.get()) handler.postDelayed(tick, intervalMs) }
    fun start() { if (running.compareAndSet(false, true)) { AppLog.i(TAG, "START target=$target interval=${intervalMs}ms"); handler.post(tick) } }
    fun stop() { running.set(false); handler.removeCallbacksAndMessages(null); thread.quitSafely(); try { thread.join(1500) } catch (_: InterruptedException) {}; AppLog.i(TAG, "STOP target=$target frames=$captured black=$blackFrames errors=$failures") }
    companion object { private const val TAG = "HdmiFrameTapper" }
}
