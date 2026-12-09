package tarjimplay.app.ui

import tarjimplay.app.AppLog
import android.app.Activity
import android.os.Bundle
import android.util.Base64
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.metallic.chiaki.lib.ChiakiLog
import com.metallic.chiaki.lib.CreateError
import com.metallic.chiaki.lib.Regist
import com.metallic.chiaki.lib.RegistEvent
import com.metallic.chiaki.lib.RegistEventCanceled
import com.metallic.chiaki.lib.RegistEventFailed
import com.metallic.chiaki.lib.RegistEventSuccess
import com.metallic.chiaki.lib.RegistInfo
import com.metallic.chiaki.lib.Target
import tarjimplay.app.R
import tarjimplay.app.settings.AppSettings
import tarjimplay.core.RegistrationInput
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "RegisterActivity"

/** One-time pairing with the console. Saves the keys that later connections need. */
class RegisterActivity : Activity() {

    private lateinit var editHost: EditText
    private lateinit var editAccount: EditText
    private lateinit var editPin: EditText
    private lateinit var tvStatus: TextView
    private lateinit var btnRegister: Button
    private lateinit var settings: AppSettings

    // AtomicReference + a recheck-after-publish on the background thread (mirrors
    // ChiakiSession's start/stop pattern) closes the race where the user leaves this screen
    // in the instant between the native Regist object being created and this field being set:
    // without it, that object would never be stopped or disposed, leaking a live native
    // registration attempt and its background thread for the rest of the app's run.
    private val registRef = AtomicReference<Regist?>(null)
    private val destroyed = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_register)
        settings = AppSettings(this)

        editHost = findViewById(R.id.editRegHost)
        editAccount = findViewById(R.id.editAccount)
        editPin = findViewById(R.id.editRegPin)
        tvStatus = findViewById(R.id.tvRegStatus)
        btnRegister = findViewById(R.id.btnDoRegister)

        val hostFromIntent = intent.getStringExtra(EXTRA_HOST).orEmpty()
        editHost.setText(if (hostFromIntent.isNotEmpty()) hostFromIntent else settings.hostIp)
        editAccount.setText(settings.psnAccountIdBase64)

        // The PIN is entered with the on-screen keypad, so it never depends on the TV system keyboard.
        editPin.showSoftInputOnFocus = false
        buildKeypad()

        btnRegister.setOnClickListener { startRegister() }
        findViewById<Button>(R.id.btnRegBack).setOnClickListener { finish() }
    }

    private fun buildKeypad() {
        val pad = findViewById<LinearLayout>(R.id.pinKeypad)
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf(KEY_BACKSPACE, "0", KEY_CLEAR),
        )
        for (row in rows) {
            val rowView = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (key in row) {
                val button = Button(this).apply {
                    text = when (key) {
                        KEY_BACKSPACE -> getString(R.string.key_backspace)
                        KEY_CLEAR -> getString(R.string.key_clear)
                        else -> key
                    }
                    textSize = 20f
                    isFocusable = true
                    setOnClickListener { onKeypad(key) }
                }
                val params = LinearLayout.LayoutParams(dp(92), dp(52)).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
                rowView.addView(button, params)
            }
            pad.addView(rowView)
        }
    }

    private fun onKeypad(key: String) {
        val current = editPin.text.toString()
        val next = when (key) {
            KEY_BACKSPACE -> current.dropLast(1)
            KEY_CLEAR -> ""
            else -> if (current.length < PIN_LENGTH) current + key else current
        }
        editPin.setText(next)
        editPin.setSelection(next.length)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun startRegister() {
        val host = editHost.text.toString().trim()
        if (!RegistrationInput.isIpv4(host)) {
            tvStatus.setText(R.string.err_ip)
            return
        }
        val cleanedAccount = RegistrationInput.cleanAccountId(editAccount.text.toString())
        val accountBytes = cleanedAccount?.let {
            runCatching { Base64.decode(it, Base64.DEFAULT) }.getOrNull()
        }
        if (cleanedAccount == null || accountBytes == null || accountBytes.size != 8) {
            tvStatus.setText(R.string.err_account)
            return
        }
        val pin = RegistrationInput.parsePin(editPin.text.toString())
        if (!pin.isPresent) {
            tvStatus.setText(R.string.err_pin)
            return
        }

        btnRegister.isEnabled = false
        tvStatus.setText(R.string.status_registering)
        releaseRegist()

        Thread({
            try {
                val info = RegistInfo(
                    target = Target.PS5_1,
                    host = host,
                    broadcast = false,
                    psnOnlineId = null,
                    psnAccountId = accountBytes,
                    pin = pin.asInt,
                )
                val log = ChiakiLog(ChiakiLog.Level.ALL) { level, text -> AppLog.i("Regist", "[$level] $text") }
                val r = Regist(info, log) { event ->
                    runOnUiThread { onRegistEvent(event, host, cleanedAccount) }
                }
                registRef.set(r)
                // The user may have left this screen while the native object above was being
                // created. Recheck now that it is published: if so, this thread disposes it
                // itself instead of leaving it to leak (see releaseRegist()'s matching getAndSet).
                if (destroyed.get()) releaseRegist()
            } catch (e: CreateError) {
                runOnUiThread {
                    btnRegister.isEnabled = true
                    tvStatus.text = getString(R.string.err_create, e.errorCode.value)
                }
            } catch (e: Throwable) {
                AppLog.e(TAG, "register failed to start", e)
                runOnUiThread {
                    btnRegister.isEnabled = true
                    tvStatus.text = getString(R.string.err_native, e.javaClass.simpleName)
                }
            }
        }, "RegistStart").start()
    }

    private fun onRegistEvent(event: RegistEvent, host: String, accountBase64: String) {
        if (isFinishing || isDestroyed) return  // Activity gone before native callback arrived
        btnRegister.isEnabled = true
        AppLog.i(TAG, "registration result: " + event.javaClass.simpleName)
        when (event) {
            is RegistEventSuccess -> {
                val registKey = event.host.rpRegistKey
                val rpKey = event.host.rpKey
                if (registKey == null || rpKey == null) {
                    tvStatus.setText(R.string.register_failed)
                } else {
                    settings.hostIp = host
                    settings.psnAccountIdBase64 = accountBase64
                    settings.registKeyBase64 = Base64.encodeToString(registKey, Base64.NO_WRAP)
                    settings.morningBase64 = Base64.encodeToString(rpKey, Base64.NO_WRAP)
                    settings.isPs5 = event.host.target?.isPS5 ?: true
                    tvStatus.setText(R.string.register_success)
                    setResult(RESULT_OK)
                }
            }
            RegistEventFailed -> tvStatus.setText(R.string.register_failed)
            RegistEventCanceled -> tvStatus.setText(R.string.register_cancelled)
        }
        releaseRegist()
    }

    private fun releaseRegist() {
        // getAndSet is atomic: if this races with the recheck in startRegister()'s background
        // thread, exactly one of the two calls gets the real object and disposes it once.
        val r = registRef.getAndSet(null) ?: return
        Thread({
            try { r.stop() } catch (e: Throwable) { AppLog.e(TAG, "regist.stop() threw", e) }
            try { r.dispose() } catch (e: Throwable) { AppLog.e(TAG, "regist.dispose() threw", e) }
        }, "RegistStop").also { it.isDaemon = true }.start()
    }

    override fun onDestroy() {
        destroyed.set(true)
        releaseRegist()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_HOST = "host"
        private const val PIN_LENGTH = 8
        private const val KEY_BACKSPACE = "<"
        private const val KEY_CLEAR = "C"
    }
}
