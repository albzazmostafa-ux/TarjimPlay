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
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "Narrator"

private const val ASSET_MODEL = "tts/ar_JO-kareem-medium.onnx"
private const val ASSET_TOKENS = "tts/tokens.txt"
private const val ASSET_ESPEAK_DIR = "tts/espeak-ng-data"

/**
 * Offline Arabic narration using the bundled Piper VITS model.
 *
 * Model loading and synthesis run on a dedicated background thread. Playback uses
 * PCM 16-bit streaming rather than PCM float/static mode because PCM 16-bit is
 * supported more consistently by Android TV audio drivers.
 */
class Narrator(private val context: Context) {

    private val thread = HandlerThread("Narrator").also { it.start() }
    private val handler = Handler(thread.looper)

    @Volatile private var closed = false
    @Volatile private var tts: OfflineTts? = null
    @Volatile private var loadFailed = false

    private val pendingText = AtomicReference<String?>(null)
    private val currentTrack = AtomicReference<AudioTrack?>(null)
    private val requestId = AtomicLong(0L)

    init {
        handler.post {
            if (closed) return@post
            try {
                val vits = OfflineTtsVitsModelConfig(
                    model = ASSET_MODEL,
                    lexicon = "",
                    tokens = ASSET_TOKENS,
                    dataDir = ASSET_ESPEAK_DIR,
                    dictDir = "",
                    noiseScale = 0.667f,
                    noiseScaleW = 0.8f,
                    lengthScale = 1.0f,
                )
                val modelConfig = OfflineTtsModelConfig(vits = vits).apply {
                    numThreads = 2
                    debug = false
                }
                val config = OfflineTtsConfig().apply {
                    model = modelConfig
                    maxNumSentences = 1
                }
                val engine = OfflineTts(context.assets, config)
                val sampleRate = engine.sampleRate()
                if (sampleRate <= 0) throw IllegalStateException("Invalid TTS sample rate: $sampleRate")
                tts = engine
                AppLog.i(TAG, "Arabic voice loaded; sampleRate=$sampleRate")
            } catch (error: Throwable) {
                loadFailed = true
                AppLog.e(TAG, "Failed to load Arabic TTS voice", error)
            }
        }
    }

    /** Queues only the newest subtitle. speed: 0.5x–2.0x. */
    fun speak(text: String, speed: Float) {
        if (closed || text.isBlank()) return

        val id = requestId.incrementAndGet()
        pendingText.set(text)

        // Stop currently playing audio immediately; do not wait for the handler queue.
        currentTrack.getAndSet(null)?.let { safeRelease(it) }

        handler.post {
            if (closed || id != requestId.get()) return@post
            val toSpeak = pendingText.getAndSet(null) ?: return@post
            val engine = tts
            if (engine == null) {
                if (!loadFailed) {
                    // The model-load task is posted before speech tasks. This is a safety
                    // fallback for an unusually fast subtitle arriving during initialization.
                    pendingText.set(toSpeak)
                    handler.postDelayed({
                        if (!closed && id == requestId.get()) {
                            val retry = pendingText.getAndSet(null)
                            if (retry != null) synthesize(retry, speed, id)
                        }
                    }, 250L)
                }
                return@post
            }
            synthesize(toSpeak, speed, id)
        }
    }

    private fun synthesize(text: String, speed: Float, id: Long) {
        val engine = tts ?: return
        try {
            val audio = engine.generate(text, 0, speed.coerceIn(0.5f, 2.0f))
            if (!closed && id == requestId.get()) {
                playBlocking(audio.samples, audio.sampleRate, id)
            }
        } catch (error: Throwable) {
            AppLog.e(TAG, "Arabic speech synthesis failed", error)
        }
    }

    /** Stops narration without releasing the loaded voice. */
    fun stopSpeaking() {
        requestId.incrementAndGet()
        pendingText.set(null)
        currentTrack.getAndSet(null)?.let { safeRelease(it) }
    }

    fun close() {
        if (closed) return
        closed = true
        requestId.incrementAndGet()
        pendingText.set(null)
        currentTrack.getAndSet(null)?.let { safeRelease(it) }

        handler.post {
            try {
                tts?.release()
            } catch (error: Throwable) {
                AppLog.e(TAG, "TTS release failed", error)
            } finally {
                tts = null
            }
        }
        thread.quitSafely()
    }

    private fun playBlocking(samples: FloatArray, sampleRate: Int, id: Long) {
        if (samples.isEmpty() || sampleRate <= 0 || closed || id != requestId.get()) return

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
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(16 * 1024)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (error: Throwable) {
            AppLog.e(TAG, "AudioTrack creation failed", error)
            return
        }

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            AppLog.e(TAG, "AudioTrack was not initialized")
            safeRelease(track)
            return
        }

        val previous = currentTrack.getAndSet(track)
        previous?.let { safeRelease(it) }

        // A new subtitle may have arrived between creating the track and publishing it.
        if (closed || id != requestId.get()) {
            if (currentTrack.compareAndSet(track, null)) safeRelease(track)
            return
        }

        try {
            track.play()
            val chunkSize = 2048
            var offset = 0
            while (offset < samples.size && !closed && id == requestId.get()) {
                val count = minOf(chunkSize, samples.size - offset)
                val pcm = ShortArray(count)
                for (i in 0 until count) {
                    val value = (samples[offset + i].coerceIn(-1.0f, 1.0f) * 32767.0f).toInt()
                    pcm[i] = value.toShort()
                }

                val written = track.write(pcm, 0, count, AudioTrack.WRITE_BLOCKING)
                if (written < 0) {
                    throw IllegalStateException("AudioTrack.write failed: $written")
                }
                if (written == 0) break
                offset += written
            }

            // Wait only while this subtitle is still current. A newer line interrupts it.
            while (!closed && id == requestId.get() &&
                track.playbackHeadPosition.toLong() < samples.size.toLong()) {
                Thread.sleep(20L)
            }
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (error: Throwable) {
            if (!closed && id == requestId.get()) {
                AppLog.e(TAG, "Audio playback failed", error)
            }
        } finally {
            if (currentTrack.compareAndSet(track, null)) safeRelease(track)
        }
    }

    private fun safeRelease(track: AudioTrack) {
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
        } catch (error: Throwable) {
            AppLog.e(TAG, "AudioTrack pause failed", error)
        }
        try {
            track.flush()
        } catch (_: Throwable) {
            // The track may already have been released by the audio system.
        }
        try {
            track.release()
        } catch (error: Throwable) {
            AppLog.e(TAG, "AudioTrack release failed", error)
        }
    }
}
