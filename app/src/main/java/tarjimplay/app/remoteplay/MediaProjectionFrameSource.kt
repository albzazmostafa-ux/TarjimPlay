package tarjimplay.app.remoteplay

import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import tarjimplay.app.AppLog
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "ProjectionFrames"

/**
 * Captures the screen through MediaProjection (the official Android screen-capture API). The
 * user must approve the capture dialog each time. Frames are delivered at most once per
 * [intervalMs] so the OCR pipeline sees the same cadence as the other sources.
 *
 * Whether the TV's HDMI picture appears in this capture is device-specific and unverified: if the
 * TV draws it on a hardware overlay, the captured frames will be black, which the diagnostics
 * logged by GameActivity will show.
 */
class MediaProjectionFrameSource(
    private val projection: MediaProjection,
    private val width: Int,
    private val height: Int,
    private val densityDpi: Int,
    private val intervalMs: Long,
    private val onFrame: (Bitmap) -> Unit,
) {
    private val thread = HandlerThread("ProjectionFrames").also { it.start() }
    private val handler = Handler(thread.looper)
    private val running = AtomicBoolean(false)
    private var reader: ImageReader? = null
    private var display: android.hardware.display.VirtualDisplay? = null
    private var lastDeliveredMs = 0L

    fun start() {
        if (!running.compareAndSet(false, true)) return
        handler.post {
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    projection.registerCallback(object : MediaProjection.Callback() {}, handler)
                }
                val r = ImageReader.newInstance(width, height, android.graphics.PixelFormat.RGBA_8888, 2)
                reader = r
                r.setOnImageAvailableListener({ ir -> onImage(ir) }, handler)
                display = projection.createVirtualDisplay(
                    "TarjimPlayCapture", width, height, densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    r.surface, null, handler,
                )
                AppLog.i(TAG, "virtual display created ${width}x$height")
            } catch (e: Throwable) {
                AppLog.e(TAG, "could not start screen capture", e)
                running.set(false)
            }
        }
    }

    fun stop() {
        running.set(false)
        handler.post {
            try { display?.release() } catch (e: Throwable) { AppLog.e(TAG, "display.release() threw", e) }
            try { reader?.close() } catch (e: Throwable) { AppLog.e(TAG, "reader.close() threw", e) }
            try { projection.stop() } catch (e: Throwable) { AppLog.e(TAG, "projection.stop() threw", e) }
            display = null
            reader = null
            thread.quitSafely()
        }
    }

    private fun onImage(ir: ImageReader) {
        val image = ir.acquireLatestImage() ?: return
        try {
            val now = SystemClock.elapsedRealtime()
            if (!running.get() || now - lastDeliveredMs < intervalMs) return
            lastDeliveredMs = now
            onFrame(imageToBitmap(image))
        } catch (e: Throwable) {
            AppLog.e(TAG, "converting a captured image failed", e)
        } finally {
            image.close()
        }
    }

    /** RGBA_8888 planes can have row padding; copy the padded rows, then crop to the real width. */
    private fun imageToBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val pixelStride = plane.pixelStride
        val rowPadding = plane.rowStride - pixelStride * width
        val padded = Bitmap.createBitmap(width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888)
        padded.copyPixelsFromBuffer(plane.buffer)
        return if (padded.width == width) padded else Bitmap.createBitmap(padded, 0, 0, width, height)
    }
}
