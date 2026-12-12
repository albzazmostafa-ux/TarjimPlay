package tarjimplay.app.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import tarjimplay.app.R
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
        findViewById<Button>(R.id.btnHdmi).setOnClickListener {
            if (settings.hdmiFeatureEnabled) {
                startActivity(Intent(this, HdmiActivity::class.java))
            } else {
                tvStatus.setText(R.string.hdmi_feature_disabled)
            }
        }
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
        tvStatus.setText(
            if (settings.isRegistered) R.string.status_registered else R.string.status_not_registered
        )
    }

    private fun startConnect() {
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
