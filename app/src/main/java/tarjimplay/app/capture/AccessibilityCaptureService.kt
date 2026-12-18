package tarjimplay.app.capture

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.hardware.HardwareBuffer
import android.os.Build
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import tarjimplay.app.AppLog

/**
 * One-shot display screenshot test using the public Android AccessibilityService API.
 * The service does not inspect accessibility nodes or upload anything.
 */
class AccessibilityCaptureService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeService = this
        AppLog.i(TAG, "Accessibility screenshot service connected")
        resultListener?.invoke(null, "خدمة Accessibility مفعّلة وجاهزة للاختبار")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally unused. We only request a screenshot after the user presses the test button.
    }

    override fun onInterrupt() {
        AppLog.i(TAG, "Accessibility service interrupted")
    }

    override fun onDestroy() {
        if (activeService === this) activeService = null
        AppLog.i(TAG, "Accessibility screenshot service disconnected")
        super.onDestroy()
    }

    fun captureOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            report(null, "يلزم Android 11 أو أحدث لواجهة التقاط Accessibility")
            return
        }
        AppLog.i(TAG, "Requesting one Accessibility screenshot of the default display")
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(result: ScreenshotResult) {
                        var buffer: HardwareBuffer? = null
                        var hardwareBitmap: Bitmap? = null
                        try {
                            val receivedBuffer = result.hardwareBuffer
                            buffer = receivedBuffer
                            hardwareBitmap = Bitmap.wrapHardwareBuffer(receivedBuffer, result.colorSpace)
                            if (hardwareBitmap == null) {
                                report(null, "وصلت نتيجة الالتقاط لكن تعذّر تحويلها إلى صورة")
                                return
                            }
                            val softwareBitmap = hardwareBitmap.copy(Bitmap.Config.ARGB_8888, false)
                            if (softwareBitmap == null) {
                                report(null, "تعذّر نسخ الصورة إلى ذاكرة قابلة للفحص")
                                return
                            }
                            AppLog.i(TAG, "Accessibility screenshot received: ${softwareBitmap.width}x${softwareBitmap.height}")
                            report(softwareBitmap, "تم التقاط صورة الشاشة بواسطة Accessibility")
                        } catch (error: Throwable) {
                            AppLog.e(TAG, "Could not decode Accessibility screenshot", error)
                            report(null, "خطأ في معالجة صورة Accessibility: ${error.message}")
                        } finally {
                            try { hardwareBitmap?.recycle() } catch (_: Throwable) {}
                            try { buffer?.close() } catch (_: Throwable) {}
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        AppLog.e(TAG, "Accessibility takeScreenshot failed: errorCode=$errorCode")
                        report(null, "رفض النظام التقاط الصورة (رمز الخطأ $errorCode)")
                    }
                }
            )
        } catch (error: Throwable) {
            AppLog.e(TAG, "Accessibility takeScreenshot threw an exception", error)
            report(null, "تعذّر بدء الالتقاط: ${error.javaClass.simpleName}: ${error.message}")
        }
    }

    private fun report(bitmap: Bitmap?, message: String) {
        resultListener?.invoke(bitmap, message)
    }

    companion object {
        private const val TAG = "A11yCaptureTest"

        @Volatile private var activeService: AccessibilityCaptureService? = null
        @Volatile var resultListener: ((Bitmap?, String) -> Unit)? = null

        fun isConnected(): Boolean = activeService != null

        fun requestOneShot(): Boolean {
            val service = activeService ?: return false
            service.captureOnce()
            return true
        }
    }
}
