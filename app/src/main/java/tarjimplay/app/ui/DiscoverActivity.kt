package tarjimplay.app.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import com.metallic.chiaki.lib.DiscoveryHost
import tarjimplay.app.R
import tarjimplay.app.remoteplay.DiscoveryManager

class DiscoverActivity : Activity() {

    private lateinit var tvHint: TextView
    private lateinit var adapter: ArrayAdapter<String>
    private val hosts = mutableListOf<DiscoveryHost>()
    private var discovery: DiscoveryManager? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_discover)

        val list = findViewById<ListView>(R.id.listHosts)
        tvHint = findViewById(R.id.tvDiscoverHint)
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf<String>())
        list.adapter = adapter

        list.setOnItemClickListener { _, _, position, _ ->
            val addr = hosts.getOrNull(position)?.hostAddr ?: return@setOnItemClickListener
            setResult(RESULT_OK, Intent().putExtra(RESULT_HOST_IP, addr))
            finish()
        }
        findViewById<Button>(R.id.btnBack).setOnClickListener { finish() }

        discovery = DiscoveryManager { updated ->
            runOnUiThread {
                hosts.clear()
                hosts.addAll(updated)
                adapter.clear()
                hosts.forEach { h ->
                    val name = h.hostName ?: "PlayStation"
                    val type = h.hostType ?: ""
                    adapter.add("$name $type  ${h.hostAddr ?: ""}  ${h.state ?: ""}".trim())
                }
                tvHint.text = if (hosts.isEmpty()) {
                    getString(R.string.hint_scanning)
                } else {
                    getString(R.string.status_found_count, hosts.size)
                }
            }
        }
        discovery?.start()
    }

    override fun onDestroy() {
        discovery?.stop()
        super.onDestroy()
    }

    companion object {
        const val RESULT_HOST_IP = "host_ip"
    }
}
