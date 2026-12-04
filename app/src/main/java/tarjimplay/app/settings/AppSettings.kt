package tarjimplay.app.settings

import android.content.Context
import android.content.SharedPreferences

/** Stores PS5 host IP, PIN, and subtitle preferences persistently on the TV. */
class AppSettings(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("agt_prefs", Context.MODE_PRIVATE)

    var hostIp: String
        get() = prefs.getString("host_ip", "") ?: ""
        set(v) = prefs.edit().putString("host_ip", v).apply()

    var registKeyBase64: String
        get() = prefs.getString("regist_key", "") ?: ""
        set(v) = prefs.edit().putString("regist_key", v).apply()

    var morningBase64: String
        get() = prefs.getString("morning", "") ?: ""
        set(v) = prefs.edit().putString("morning", v).apply()

    var subtitleVertical: Int
        get() = prefs.getInt("sub_vertical", 85)
        set(v) = prefs.edit().putInt("sub_vertical", v).apply()

    var subtitleFontSize: Int
        get() = prefs.getInt("sub_font_size", 22)
        set(v) = prefs.edit().putInt("sub_font_size", v).apply()
}
