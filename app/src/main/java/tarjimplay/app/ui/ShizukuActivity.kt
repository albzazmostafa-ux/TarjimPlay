package tarjimplay.app.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import rikka.shizuku.Shizuku
import tarjimplay.app.AppLog

/** User-controlled Shizuku bridge. It never starts ADB by itself; Shizuku must be started first. */
class ShizukuActivity : Activity() {
    private lateinit var status: TextView
    private val requestCode = 4817

    private val binderListener = Shizuku.OnBinderReceivedListener { refresh() }
    private val binderDeadListener = Shizuku.OnBinderDeadListener { refresh() }
    private val permissionListener = Shizuku.OnRequestPermissionResultListener { code, result ->
        if (code == requestCode) {
            AppLog.i("Shizuku", "permission result=$result")
            refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            setBackgroundColor(Color.rgb(8, 17, 29))
        }
        val title = TextView(this).apply {
            text = "ربط TarjimPlay مع Shizuku"
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        status = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.rgb(220, 230, 240))
            setTextIsSelectable(true)
            setPadding(0, dp(18), 0, dp(18))
        }
        root.addView(title, LinearLayout.LayoutParams(-1, -2))
        root.addView(status, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(Button(this).apply {
            text = "تحديث حالة Shizuku"
            setOnClickListener { refresh() }
        }, LinearLayout.LayoutParams(-1, dp(50)))
        root.addView(Button(this).apply {
            text = "طلب صلاحية Shizuku"
            setOnClickListener { requestShizukuPermission() }
        }, LinearLayout.LayoutParams(-1, dp(50)))
        root.addView(Button(this).apply {
            text = "فتح تطبيق Shizuku"
            setOnClickListener {
                val launch = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                if (launch != null) startActivity(launch)
                else status.text = "تطبيق Shizuku غير مثبت. ثبّته أولاً ثم ابدأ الخدمة من داخله."
            }
        }, LinearLayout.LayoutParams(-1, dp(50)))
        root.addView(Button(this).apply {
            text = "فتح إعدادات تصحيح الأخطاء اللاسلكي"
            setOnClickListener {
                try { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
                catch (_: Throwable) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
            }
        }, LinearLayout.LayoutParams(-1, dp(50)))
        root.addView(Button(this).apply {
            text = "رجوع"
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(-1, dp(50)))
        setContentView(root)

        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionListener)
        refresh()
    }

    private fun requestShizukuPermission() {
        try {
            if (!Shizuku.pingBinder()) {
                status.text = "Shizuku غير مشغّل. افتح تطبيق Shizuku وابدأ الخدمة عبر Wireless debugging أولاً."
                return
            }
            if (Shizuku.isPreV11()) {
                status.text = "إصدار خادم Shizuku قديم وغير مدعوم. حدّث تطبيق Shizuku."
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                status.text = "الصلاحية ممنوحة بالفعل.\n" + privilegeDescription()
                return
            }
            Shizuku.requestPermission(requestCode)
            status.text = "تم إرسال طلب الإذن. وافق على TarjimPlay في نافذة Shizuku."
        } catch (t: Throwable) {
            status.text = "تعذّر طلب الإذن: ${t.javaClass.simpleName}: ${t.message}"
            AppLog.e("Shizuku", "permission request failed", t)
        }
    }

    private fun refresh() {
        try {
            if (!Shizuku.pingBinder()) {
                status.text = "الحالة: Shizuku غير متصل\n\n1) ثبّت تطبيق Shizuku على التلفزيون.\n2) افتحه وابدأ الخدمة باستخدام تصحيح الأخطاء اللاسلكي.\n3) ارجع إلى TarjimPlay واضغط تحديث الحالة.\n\nملاحظة: تفعيل USB debugging وحده لا يشغّل Shizuku."
                return
            }
            val uid = Shizuku.getUid()
            val permission = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            status.text = "الحالة: Shizuku متصل\nخادم Shizuku UID: $uid\nنوع الصلاحية: ${if (uid == 2000) "ADB / shell" else if (uid == 0) "ROOT" else "غير معروف"}\nإذن TarjimPlay: ${if (permission) "ممنوح" else "غير ممنوح"}\n\n${if (permission) privilegeDescription() else "اضغط طلب صلاحية Shizuku ووافق على الطلب."}"
        } catch (t: Throwable) {
            status.text = "خطأ أثناء فحص Shizuku: ${t.javaClass.simpleName}: ${t.message}"
        }
    }

    private fun privilegeDescription(): String =
        "تم ربط TarjimPlay بخادم Shizuku. هذا يمنح التطبيق واجهة تنفيذ بامتيازات الخادم (عادة UID 2000 عند تشغيل Shizuku عبر ADB)، ولا يحوّل التطبيق إلى تطبيق نظام ولا يضمن صلاحية التقاط فيديو HDMI. سنستخدم هذا الجسر لاحقاً لاختبار واجهات TV Input المسموح بها من النظام."

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
