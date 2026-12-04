package tarjimplay.app.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.*
import tarjimplay.app.R
import tarjimplay.app.remoteplay.DiscoveryManager
import com.metallic.chiaki.lib.DiscoveryHost

class DiscoverActivity : Activity() {

    private lateinit var listHosts: ListView
    private lateinit var tvHint: TextView
    private val hosts = mutableListOf<DiscoveryHost>()
    private lateinit var adapter: ArrayAdapter<String>
    private var discovery: DiscoveryManager? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_discover)

        listHosts = findViewById(R.id.listHosts)
        tvHint = findViewById(R.id.tvDiscoverHint)

        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf())
        listHosts.adapter = adapter

        listHosts.setOnItemClickListener { _, _, position, _ ->
            val host = hosts.getOrNull(position) ?: return@setOnItemClickListener
            val result = Intent().putExtra(RESULT_HOST_IP, host.hostIp ?: "")
            setResult(RESULT_OK, result)
            finish()
        }

        findViewById<Button>(R.id.btnBack).setOnClickListener { finish() }

        discovery = DiscoveryManager { updatedHosts ->
            runOnUiThread {
                hosts.clear()
                hosts.addAll(updatedHosts)
                adapter.clear()
                hosts.forEach { h ->
                    adapter.add("${h.apName ?: "PS Console"} — ${h.hostIp ?: ""}")
                }
                tvHint.text = if (hosts.isEmpty())
                    getString(R.string.hint_scanning)
                else
                    "${hosts.size} جهاز"
            }
        }
        discovery?.start()
    }

    override fun onDestroy() {
        discovery?.stop()
        super.onDestroy()
    }

    companion object { const val RESULT_HOST_IP = "host_ip" }
}
