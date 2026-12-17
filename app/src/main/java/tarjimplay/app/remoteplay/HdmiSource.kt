package tarjimplay.app.remoteplay

import android.content.Context
import android.media.tv.TvContract
import android.media.tv.TvView
import tarjimplay.app.AppLog

private const val TAG = "HdmiSource"

/**
 * Displays one of the TV's own built-in HDMI passthrough inputs inside a [TvView], the same
 * mechanism GameTranslator's Android TV app uses (android.media.tv.TvView / TvInputManager —
 * see docs/FIXES_v1.9.md for the source this was read from). This is NOT a software capture
 * card or any invented workaround: it is the public Android TV Input Framework, and it requires
 * no extra permission. Whether this TV's Android build actually reports any TYPE_HDMI
 * passthrough input is device-specific and could not be verified without one in hand.
 */
class HdmiSource(
    context: Context,
    private val onStatus: (Status) -> Unit,
) {
    enum class Status { CONNECTING, PLAYING, INPUT_ERROR, SOURCE_ERROR }

    val view: TvView = TvView(context)
    private val session = HdmiSession()

    init {
        view.setCallback(object : TvView.TvInputCallback() {
            override fun onConnectionFailed(inputId: String) = onStatus(Status.INPUT_ERROR)
            override fun onDisconnected(inputId: String) = onStatus(Status.INPUT_ERROR)
            override fun onVideoAvailable(inputId: String) = onStatus(Status.PLAYING)
            override fun onVideoUnavailable(inputId: String, reason: Int) = onStatus(Status.INPUT_ERROR)
        })
    }

    /** Tunes to the given input id (one of [HdmiInputs.list]'s ids). Retunes only if it changed. */
    fun tune(inputId: String) {
        if (!session.want(inputId)) return
        try {
            view.tune(inputId, TvContract.buildChannelUriForPassthroughInput(inputId))
        } catch (e: Throwable) {
            AppLog.e(TAG, "tune() failed for $inputId", e)
            onStatus(Status.SOURCE_ERROR)
        }
    }

    /** Call when the screen is no longer visible, without fully tearing the session down. */
    fun pause() {
        if (session.toBackground()) {
            try { view.reset() } catch (e: Throwable) { AppLog.e(TAG, "reset() on pause threw", e) }
        }
    }

    /** Call when the screen becomes visible again; re-tunes to whatever was last wanted. */
    fun resume() {
        session.toForeground()?.let { inputId ->
            try {
                view.tune(inputId, TvContract.buildChannelUriForPassthroughInput(inputId))
            } catch (e: Throwable) {
                AppLog.e(TAG, "re-tune on resume failed", e)
                onStatus(Status.SOURCE_ERROR)
            }
        }
    }

    fun close() {
        session.clear()
        try { view.reset() } catch (e: Throwable) { AppLog.e(TAG, "reset() on close threw", e) }
    }
}
