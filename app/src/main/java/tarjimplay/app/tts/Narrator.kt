package tarjimplay.app.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.HandlerThread
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import tarjimplay.app.AppLog
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "Narrator"

// Paths are relative to app assets/ (see app/src/main/assets/tts/). The espeak-ng-data folder
// is read by sherpa-onnx straight from the APK's assets at runtime; nothing is extracted to disk.
private const val ASSET_MODEL = "tts/ar_JO-kareem-medium.onnx"
private const val ASSET_TOKENS = "tts/tokens.txt"
private const val ASSET_ESPEAK_DIR = "tts/espeak-ng-data"

/**
 * Reads Arabic subtitle text aloud with an offline voice (Piper "kareem", via sherpa-onnx).
 * Model loading and speech synthesis are both blocking native calls, so everything in this
 * class runs on one dedicated background thread — never the caller's thread.
 *
 * Only the newest [speak] request is ever synthesized: if several arrive while the model is
 * still loading or busy with a previous line, only the last one proceeds, matching how
 * Pipeline already drops stale OCR frames rather than queuing a backlog.
 */
class Narrator(private val context: Context) {

    private val thread = HandlerThread("Narrator").also { it.start() }
    private val handler = Handler(thread.looper)

    @Volatile private var closed = false
    @Volatile private var tts: OfflineTts? = null
    @Volatile private var loadFailed = false

    private val pendingText = AtomicReference<String?>(null)
    private val currentTrack = AtomicReference<AudioTrack?>(null)

    init {
        handler.post {
            if (closed) return@post
            try {
                // Named-arg construction (not OfflineTtsModelConfig().apply { vits = ... }):
                // a local variable named the same as the property being assigned inside apply{}
                // made Kotlin's compiler read "vits = vits" as reassigning this function's own
                // local val to itself ("'val' cannot be reassigned") instead of setting the
                // receiver's property — renaming would have fixed it too, but calling the real
                // constructor directly removes the whole class of ambiguity.
                val vitsConfig = OfflineTtsVitsModelConfig(
                    model = ASSET_MODEL,
                    lexicon = "",
                    tokens = ASSET_TOKENS,
                    dataDir = ASSET_ESPEAK_DIR,
                    dictDir = "",
                    noiseScale = 0.667f,
                    noiseScaleW = 0.8f,
                    lengthScale = 1.0f,
                )
                val modelConfig = OfflineTtsModelConfig(vits = vitsConfig)
                val config = OfflineTtsConfig(model = modelConfig, maxNumSentences = 1)
                val engine = OfflineTts(context.assets, config)
                if (engine.sampleRate() <= 0) throw IllegalStateException("model reported sampleRate<=0")
                tts = engine
                AppLog.i(TAG, "voice loaded, sampleRate=" + engine.sampleRate())
            } catch (e: Throwable) {
                // A failed voice load must never take the rest of the app down with it —
                // narration simply stays unavailable for this session.
                loadFailed = true
                AppLog.e(TAG, "failed to load TTS voice", e)
            }
        }
    }

    /**
     * Queues [text] to be read aloud at the given [speed] (1.0 = normal). Safe to call often.
     *
     * Fix: whatever is currently playing is stopped right here, on the caller's thread, the
     * instant a newer line arrives — not queued behind it. The previous version only recorded
     * the new text and posted a runnable to the single worker thread; if that thread was still
     * deep inside the native generate() call or inside the post-playback sleep for the *older*
     * line, the new runnable simply waited its turn, so the old line kept playing to the end
     * before the new one ever started. Stopping playback here closes that gap. The remaining
     * case — a new line arriving while the old one is still being *synthesized* (so nothing is
     * playing yet to stop) — is closed by the pendingText recheck in [speak]'s posted runnable:
     * a stale synthesis result is discarded instead of played if a newer request is already
     * waiting by the time it completes.
     */
    fun speak(text: String, speed: Float) {
        if (closed || text.isBlank()) return
        currentTrack.getAndSet(null)?.let { safeRelease(it) }
        pendingText.set(text)
        handler.post {
            val toSpeak = pendingText.getAndSet(null) ?: return@post
            val engine = tts
            if (engine == null) {
                if (!loadFailed) AppLog.i(TAG, "speak() called before the voice finished loading — skipped")
                return@post
            }
            try {
                val audio = engine.generate(toSpeak, 0, speed.coerceIn(0.5f, 2.0f))
                // A newer line may have arrived while this one was being synthesized — if so,
                // it is already waiting in pendingText, so this now-stale result is dropped
                // instead of being played out of order.
                if (!closed && pendingText.get() == null) playBlocking(audio.samples, audio.sampleRate)
            } catch (e: Throwable) {
                AppLog.e(TAG, "generate() failed", e)
            }
        }
    }

    /** Stops any narration in progress without closing the engine (used when the toggle is turned off). */
    fun stopSpeaking() {
        pendingText.set(null)
        currentTrack.getAndSet(null)?.let { safeRelease(it) }
    }

    fun close() {
        closed = true
        handler.post {
            currentTrack.getAndSet(null)?.let { safeRelease(it) }
            try { tts?.release() } catch (e: Throwable) { AppLog.e(TAG, "tts.release() threw", e) }
            tts = null
        }
        thread.quitSafely()
    }

    // --------------------------------------------------------------------- internal

    private fun playBlocking(samples: FloatArray, sampleRate: Int) {
        if (samples.isEmpty()) return
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(samples.size * 4)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        } catch (e: Throwable) {
            AppLog.e(TAG, "AudioTrack.Builder failed", e)
            return
        }

        // Swap in the new track; whichever call ends up owning the displaced one (here, or the
        // older call's own sleep-then-release below) is decided atomically by this reference,
        // so a track is never released twice and never leaked — same ownership-transfer pattern
        // used for the native Chiaki session and the registration object.
        currentTrack.getAndSet(track)?.let { safeRelease(it) }

        track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
        track.play()
        val durationMs = samples.size.toLong() * 1000L / sampleRate + 150
        try { Thread.sleep(durationMs) } catch (_: InterruptedException) {}
        if (currentTrack.compareAndSet(track, null)) safeRelease(track)
        // Else: a newer utterance already replaced this track (and owns releasing it).
    }

    private fun safeRelease(track: AudioTrack) {
        try { track.stop() } catch (e: Throwable) { AppLog.e(TAG, "track.stop() threw", e) }
        try { track.release() } catch (e: Throwable) { AppLog.e(TAG, "track.release() threw", e) }
    }
}
