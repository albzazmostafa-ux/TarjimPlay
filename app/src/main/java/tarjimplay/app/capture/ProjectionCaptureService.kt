package tarjimplay.app.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.ContentValues
import android.provider.MediaStore
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import tarjimplay.app.AppLog
import tarjimplay.app.HdmiCheckState
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One-shot diagnostic capture. It intentionally saves one frame only, so the user
 * can verify whether Android's MediaProjection can see the HDMI video layer.
 */
class ProjectionCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private val finished = AtomicBoolean(false)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_DATA)
        }
        if (resultCode == 0 || data == null) {
            HdmiCheckState.set(this, "projection", HdmiCheckState.FAIL, "لم تصل بيانات موافقة MediaProjection إلى خدمة الالتقاط.")
            AppLog.e(TAG, "MediaProjection test: missing screen-capture consent data")
            stopSelf()
            return START_NOT_STICKY
        }

        startCaptureNotification()
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, data)
            if (projection == null) {
                HdmiCheckState.set(this, "projection", HdmiCheckState.FAIL, "أعاد النظام MediaProjection بقيمة null رغم الموافقة.")
                AppLog.e(TAG, "MediaProjection test: getMediaProjection returned null")
                stopSelf()
                return START_NOT_STICKY
            }
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    AppLog.i(TAG, "MediaProjection token stopped by system/user")
                    cleanup()
                    stopSelf()
                }
            }, Handler(mainLooper))

            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            val width = 1280
            val height = (width.toLong() * metrics.heightPixels / metrics.widthPixels).toInt().coerceAtLeast(1)
            thread = HandlerThread("ProjectionFrameCapture").also { it.start() }
            handler = Handler(thread!!.looper)
            reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            reader?.setOnImageAvailableListener({ source ->
                if (finished.get()) {
                    try { source.acquireLatestImage()?.close() } catch (_: Throwable) {}
                    return@setOnImageAvailableListener
                }
                val image = try { source.acquireLatestImage() } catch (e: Throwable) {
                    HdmiCheckState.set(this@ProjectionCaptureService, "projection", HdmiCheckState.FAIL, "فشل استلام الإطار: ${e.javaClass.simpleName}: ${e.message}")
                    AppLog.e(TAG, "MediaProjection acquireLatestImage failed", e)
                    null
                } ?: return@setOnImageAvailableListener
                saveImage(image)
            }, handler)

            virtualDisplay = projection?.createVirtualDisplay(
                "TarjimPlay-HDMI-diagnostic",
                width, height, metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader?.surface, null, handler
            )
            AppLog.i(TAG, "MediaProjection started: virtual display ${width}x${height}; waiting for one frame")
            handler?.postDelayed({
                if (!finished.get()) {
                    HdmiCheckState.set(this@ProjectionCaptureService, "projection", HdmiCheckState.FAIL, "لم يصل أي إطار خلال 8 ثوانٍ.")
                    AppLog.e(TAG, "MediaProjection timeout: no frame received within 8 seconds")
                    cleanup()
                    stopSelf()
                }
            }, 8000L)
        } catch (e: Throwable) {
            HdmiCheckState.set(this, "projection", HdmiCheckState.FAIL, "فشل إعداد MediaProjection: ${e.javaClass.simpleName}: ${e.message}")
            AppLog.e(TAG, "MediaProjection setup failed", e)
            cleanup()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun saveImage(image: Image) {
        if (!finished.compareAndSet(false, true)) {
            image.close()
            return
        }
        try {
            val imageWidth = image.width
            val imageHeight = image.height
            val plane = image.planes[0]
            val buffer: ByteBuffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width
            val paddedWidth = imageWidth + rowPadding / pixelStride
            val padded = Bitmap.createBitmap(paddedWidth, imageHeight, Bitmap.Config.ARGB_8888)
            buffer.rewind()
            padded.copyPixelsFromBuffer(buffer)
            val bitmap = Bitmap.createBitmap(padded, 0, 0, imageWidth, imageHeight)
            // createBitmap may return the original when the crop covers the entire bitmap.
            if (bitmap !== padded) padded.recycle()
            image.close()

            var sum = 0L
            var max = 0
            var count = 0
            for (yi in 0 until 5) for (xi in 0 until 8) {
                val x = ((xi + 0.5) * bitmap.width / 8).toInt().coerceIn(0, bitmap.width - 1)
                val y = ((yi + 0.5) * bitmap.height / 5).toInt().coerceIn(0, bitmap.height - 1)
                val c = bitmap.getPixel(x, y)
                val luma = (299 * ((c shr 16) and 255) + 587 * ((c shr 8) and 255) + 114 * (c and 255)) / 1000
                sum += luma
                if (luma > max) max = luma
                count++
            }
            val mean = if (count == 0) 0.0 else sum.toDouble() / count
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "mediaprojection_hdmi_$stamp.png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/TarjimPlay")
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri == null) throw IllegalStateException("MediaStore could not create image")
            val output = contentResolver.openOutputStream(uri) ?: throw IllegalStateException("Cannot open image output")
            output.use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "PNG compression failed" }
            }
            bitmap.recycle()
            AppLog.i(TAG, "MediaProjection FRAME SAVED: $uri; ${imageWidth}x${imageHeight}; meanLuma=${"%.1f".format(Locale.US, mean)} maxLuma=$max")
            sendBroadcast(Intent(ACTION_CAPTURE_COMPLETE).setPackage(packageName).putExtra(EXTRA_IMAGE_URI, uri.toString()))
            if (mean < 3.0 && max < 12) {
                HdmiCheckState.set(this, "projection", HdmiCheckState.FAIL, "تم حفظ PNG لكن الإطار أسود تقريباً؛ قد لا يسمح نظام التلفاز بالتقاط طبقة فيديو HDMI.")
                AppLog.e(TAG, "MediaProjection result: captured frame is effectively BLACK. HDMI video may be excluded/protected by TV firmware.")
            } else {
                HdmiCheckState.set(this, "projection", HdmiCheckState.WARN, "تم حفظ إطار غير أسود، لكن لم يثبت أنه من PS5. افتح PNG وتحقق بصرياً؛ السطوع وحده لا يثبت المصدر.")
                HdmiCheckState.set(this, "ps5_image", HdmiCheckState.WARN, "الصورة غير سوداء، لكن يجب فتحها والتأكد أنها تعرض لعبة PS5 وليست واجهة التلفاز.")
                AppLog.i(TAG, "MediaProjection result: NON-BLACK frame captured. Open saved PNG to verify whether it contains PS5 video.")
            }
        } catch (e: Throwable) {
            HdmiCheckState.set(this, "projection", HdmiCheckState.FAIL, "فشل حفظ/تحليل الإطار: ${e.javaClass.simpleName}: ${e.message}")
            AppLog.e(TAG, "MediaProjection image save failed", e)
        } finally {
            try { image.close() } catch (_: Throwable) {}
            cleanup()
            stopSelf()
        }
    }

    private fun startCaptureNotification() {
        val channelId = "tarjimplay_projection_test"
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(channelId, "TarjimPlay capture test", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
        val notification = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }.setContentTitle("TarjimPlay")
            .setContentText("اختبار التقاط الشاشة — إطار واحد")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun cleanup() {
        if (!finished.getAndSet(true) && projection == null) return
        try { virtualDisplay?.release() } catch (_: Throwable) {}
        virtualDisplay = null
        try { reader?.setOnImageAvailableListener(null, null); reader?.close() } catch (_: Throwable) {}
        reader = null
        val activeProjection = projection
        projection = null
        try { activeProjection?.stop() } catch (_: Throwable) {}
        try { thread?.quitSafely() } catch (_: Throwable) {}
        thread = null
        handler = null
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "result_data"
        const val ACTION_CAPTURE_COMPLETE = "tarjimplay.app.action.PROJECTION_CAPTURE_COMPLETE"
        const val EXTRA_IMAGE_URI = "image_uri"
        private const val TAG = "MediaProjectionTest"
        private const val NOTIFICATION_ID = 7401
    }
}
