package tarjimplay.app.ui

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import tarjimplay.app.AppLog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Read-only diagnostic screen for collecting Android TV HDMI/TvInput information over ADB. */
class AdbProbeActivity : Activity() {
    private lateinit var reportView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            setBackgroundColor(0xFF101820.toInt())
        }
        val title = TextView(this).apply {
            text = "تشخيص HDMI عبر ADB"
            textSize = 22f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }
        root.addView(title, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val refresh = Button(this).apply { text = "تحديث الفحص"; setOnClickListener { refreshReport() } }
        val copy = Button(this).apply { text = "نسخ التقرير"; setOnClickListener { copyReport() } }
        actions.addView(refresh, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(8) })
        actions.addView(copy, LinearLayout.LayoutParams(0, dp(48), 1f))
        root.addView(actions)
        reportView = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFFE8F0F7.toInt())
            setTextIsSelectable(true)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val scroll = ScrollView(this)
        scroll.addView(reportView)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(10) })
        setContentView(root)
        refreshReport()
    }

    private fun refreshReport() {
        val out = StringBuilder()
        fun line(value: String) { out.append(value).append('\n') }
        line("TarjimPlay HDMI ADB probe")
        line("Time: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
        line("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
        line("Android: ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
        line("Build: ${android.os.Build.FINGERPRINT}")
        line("")

        val manager = getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
        if (manager == null) {
            line("TV_INPUT_SERVICE: unavailable")
        } else {
            line("TV_INPUT_SERVICE: available")
            val all = try { manager.tvInputList } catch (e: Throwable) {
                line("getTvInputList failed: ${e.javaClass.simpleName}: ${e.message}")
                emptyList<TvInputInfo>()
            }
            line("Total TV inputs: ${all.size}")
            all.forEachIndexed { index, input ->
                val service = try { input.serviceInfo } catch (_: Throwable) { null }
                val state = try { manager.getInputState(input.id) } catch (e: Throwable) { -1 }
                val typeName = when (input.type) {
                    TvInputInfo.TYPE_HDMI -> "HDMI"
                    TvInputInfo.TYPE_TUNER -> "TUNER"
                    TvInputInfo.TYPE_COMPOSITE -> "COMPOSITE"
                    TvInputInfo.TYPE_COMPONENT -> "COMPONENT"
                    TvInputInfo.TYPE_SVIDEO -> "SVIDEO"
                    TvInputInfo.TYPE_SCART -> "SCART"
                    TvInputInfo.TYPE_VGA -> "VGA"
                    TvInputInfo.TYPE_DVI -> "DVI"
                    else -> "TYPE_${input.type}"
                }
                val stateName = when (state) {
                    TvInputManager.INPUT_STATE_CONNECTED -> "CONNECTED"
                    TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> "CONNECTED_STANDBY"
                    TvInputManager.INPUT_STATE_DISCONNECTED -> "DISCONNECTED"
                    else -> "STATE_$state"
                }
                line("[$index] label=${input.loadLabel(this)}")
                line("    type=$typeName passthrough=${input.isPassthroughInput} state=$stateName")
                line("    id=${input.id}")
                line("    service=${service?.packageName}/${service?.name}")
                line("    serviceExported=${service?.exported} permission=${service?.permission}")
            }
        }

        line("")
        val pkgName = "com.tcl.tvinput"
        line("TCL package visibility: $pkgName")
        try {
            @Suppress("DEPRECATION")
            val pkg = packageManager.getPackageInfo(pkgName, PackageManager.GET_SERVICES)
            line("package found version=${pkg.versionName} versionCode=${pkg.longVersionCode}")
            (pkg.services ?: emptyArray()).forEach { service ->
                line("service=${service.name}")
                line("    exported=${service.exported} enabled=${service.enabled} permission=${service.permission}")
                line("    process=${service.processName}")
            }
        } catch (e: PackageManager.NameNotFoundException) {
            line("package not visible or not found: ${e.message}")
        } catch (e: Throwable) {
            line("package query failed: ${e.javaClass.simpleName}: ${e.message}")
        }
        line("")
        line("ADB commands to run from the computer:")
        line("adb shell dumpsys tv_input")
        line("adb shell dumpsys package com.tcl.tvinput")
        line("adb logcat -d -s HdmiActivity AdbProbe TarjimPlay")
        line("")
        line("Note: read-only probe. It does not bind to private TCL services, change system settings, or bypass HDMI/HDCP protection.")
        reportView.text = out.toString()
        AppLog.i("AdbProbe", "HDMI system probe refreshed; inputs=${manager?.tvInputList?.size ?: -1}")
    }

    private fun copyReport() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("TarjimPlay HDMI probe", reportView.text))
        android.widget.Toast.makeText(this, "تم نسخ التقرير", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
