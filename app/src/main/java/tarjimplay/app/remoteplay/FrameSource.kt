package tarjimplay.app.remoteplay

import android.graphics.Bitmap

/**
 * Supplies decoded game frames to the pipeline.
 *
 * The planned implementation wraps a Chiaki-based Remote Play session and taps the decoded video.
 * This is the single most important unknown: whether the decoded frame can be read by the app
 * on the target TV (TCL 55P755) at a usable rate. Verify on device before relying on it.
 */
interface FrameSource {
    fun start(listener: FrameListener)
    fun stop()
}

interface FrameListener {
    /** Called on a background thread. The bitmap is valid only for the duration of the call. */
    fun onFrame(bitmap: Bitmap, timestampMs: Long)
}
