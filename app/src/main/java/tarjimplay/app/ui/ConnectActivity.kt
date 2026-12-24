package tarjimplay.app.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import tarjimplay.app.R
import tarjimplay.app.remoteplay.HdmiInputs
import tarjimplay.app.settings.AppSettings
import tarjimplay.core.RegistrationInput

class ConnectActivity : Activity() {

    private lateinit var editIp: EditText
    private lateinit var tvStatus: TextView
    private lateinit var settings: AppSettings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_connect)
        settings = AppSettings(this)

        editIp = findViewById(R.id.editHostIp)
        tvStatus = findViewById(R.id.tvStatus)

        findViewById<Button>(R.id.btnConnect).setOnClickListener { startConnect() }
        findViewById<Button>(R.id.btnHdmiQuick).setOnClickListener { startHdmiQuick() }
        findViewById<Button>(R.id.btnRegister).setOnClickListener { openRegister() }
        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<Button>(R.id.btnDiagnostics).setOnClickListener {
            startActivity(Intent(this, DiagnosticsActivity::class.java))
        }
        findViewById<Button>(R.id.btnDiscover).setOnClickListener {
            startActivityForResult(Intent(this, DiscoverActivity::class.java), REQ_DISCOVER)
        }
    }

    override fun onResume() {
        super.onResume()
        if (settings.hostIp.isNotEmpty() && editIp.text.isNullOrEmpty()) {
            editIp.setText(settings.hostIp)
        }
        tvStatus.text = if (settings.hdmiPort > 0) {
            // Makes it obvious why the IP field below no longer matters: a source other than
            // Remote Play is active, chosen from Settings. Pressing "اتصال" here now skips
            // straight to it without touching the IP or registration fields at all.
            getString(R.string.status_hdmi_active)
        } else if (settings.isRegistered) {
            getString(R.string.status_registered)
        } else {
            getString(R.string.status_not_registered)
        }
    }

    private fun startConnect() {
        // HDMI mode does not talk to PS5 over the network at all, so it must skip the IP and
        // registration checks below entirely — those only apply to Remote Play. The settings
        // screen only *saves* which source is chosen; this button is what actually used to
        // ignore that choice and always demand an IP/registration regardless, which is why
        // picking any HDMI option here previously had no visible effect at all.
        if (settings.hdmiPort > 0) {
            startActivity(Intent(this, GameActivity::class.java))
            return
        }

        val ip = editIp.text.toString().trim()
        if (!RegistrationInput.isIpv4(ip)) {
            tvStatus.setText(R.string.err_ip)
            return
        }
        if (!settings.isRegistered) {
            tvStatus.setText(R.string.status_not_registered)
            return
        }
        settings.hostIp = ip
        startActivity(Intent(this, GameActivity::class.java).putExtra(GameActivity.EXTRA_HOST, ip))
    }

    /**
     * Quick, direct HDMI access from the main screen — no trip through Settings needed. Picks a
     * port automatically: the one HDMI input currently reporting a connected device if there is
     * exactly one, otherwise the first input whose name looks like a game console (e.g. the
     * "PLAYSTATION 5" label this TV itself has reported), otherwise simply the first HDMI input
     * listed, so pressing this always does something useful when any HDMI input exists at all.
     */
    private fun startHdmiQuick() {
        val inputs = HdmiInputs.list(this)
        val autoPort = HdmiInputs.consolePort(this).takeIf { it != 0 }
            ?: inputs.firstOrNull { HdmiInputs.looksLikeConsole(it.label) }?.port
            ?: inputs.firstOrNull()?.port

        if (autoPort == null) {
            tvStatus.setText(R.string.status_hdmi_quick_none)
            return
        }
        settings.hdmiPort = autoPort
        startActivity(Intent(this, GameActivity::class.java))
    }

    private fun openRegister() {
        val ip = editIp.text.toString().trim()
        startActivity(Intent(this, RegisterActivity::class.java).putExtra(RegisterActivity.EXTRA_HOST, ip))
    }

    @Deprecated("Kept simple for TV: result of the discovery screen")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_DISCOVER && resultCode == RESULT_OK) {
            data?.getStringExtra(DiscoverActivity.RESULT_HOST_IP)?.let { editIp.setText(it) }
        }
    }

    companion object {
        private const val REQ_DISCOVER = 1
    }
}
