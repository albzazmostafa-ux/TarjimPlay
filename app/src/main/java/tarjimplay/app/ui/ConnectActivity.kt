package tarjimplay.app.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Base64
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import tarjimplay.app.R
import tarjimplay.app.settings.AppSettings
import tarjimplay.app.remoteplay.DiscoveryManager
import com.metallic.chiaki.lib.DiscoveryHost

class ConnectActivity : Activity() {

    private lateinit var editIp: EditText
    private lateinit var editPin: EditText
    private lateinit var tvStatus: TextView
    private lateinit var settings: AppSettings
    private var discovery: DiscoveryManager? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_connect)
        settings = AppSettings(this)

        editIp = findViewById(R.id.editHostIp)
        editPin = findViewById(R.id.editPin)
        tvStatus = findViewById(R.id.tvStatus)

        // Restore saved host
        if (settings.hostIp.isNotEmpty()) editIp.setText(settings.hostIp)

        findViewById<Button>(R.id.btnConnect).setOnClickListener { startConnect() }
        findViewById<Button>(R.id.btnDiscover).setOnClickListener { openDiscover() }
    }

    private fun startConnect() {
        val ip = editIp.text.toString().trim()
        val pin = editPin.text.toString().trim()
        if (ip.isEmpty()) { tvStatus.setText(R.string.label_host_ip); return }

        settings.hostIp = ip
        tvStatus.setText(R.string.status_connecting)

        val intent = Intent(this, GameActivity::class.java).apply {
            putExtra(GameActivity.EXTRA_HOST, ip)
            putExtra(GameActivity.EXTRA_PIN, pin)
        }
        startActivity(intent)
    }

    private fun openDiscover() {
        startActivityForResult(Intent(this, DiscoverActivity::class.java), REQ_DISCOVER)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQ_DISCOVER && resultCode == RESULT_OK) {
            data?.getStringExtra(DiscoverActivity.RESULT_HOST_IP)?.let {
                editIp.setText(it)
            }
        }
    }

    override fun onDestroy() {
        discovery?.stop()
        super.onDestroy()
    }

    companion object { private const val REQ_DISCOVER = 1 }
}
