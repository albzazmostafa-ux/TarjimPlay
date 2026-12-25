package tarjimplay.app.settings

import android.content.Context
import android.content.SharedPreferences

/** Keeps the console address, registration keys and subtitle preferences on the TV. */
class AppSettings(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("tarjimplay_prefs", Context.MODE_PRIVATE)

    var hostIp: String
        get() = prefs.getString("host_ip", "") ?: ""
        set(v) = prefs.edit().putString("host_ip", v).apply()

    /** Base64 of the 16-byte registration key returned by the console. */
    var registKeyBase64: String
        get() = prefs.getString("regist_key", "") ?: ""
        set(v) = prefs.edit().putString("regist_key", v).apply()

    /** Base64 of the 16-byte remote play key ("morning") returned by the console. */
    var morningBase64: String
        get() = prefs.getString("morning", "") ?: ""
        set(v) = prefs.edit().putString("morning", v).apply()

    var psnAccountIdBase64: String
        get() = prefs.getString("psn_account_id", "") ?: ""
        set(v) = prefs.edit().putString("psn_account_id", v).apply()

    var isPs5: Boolean
        get() = prefs.getBoolean("is_ps5", true)
        set(v) = prefs.edit().putBoolean("is_ps5", v).apply()

    val isRegistered: Boolean
        get() = registKeyBase64.isNotEmpty() && morningBase64.isNotEmpty()

    var subtitleFontSize: Int
        get() = prefs.getInt("sub_font_size", 24)
        set(v) = prefs.edit().putInt("sub_font_size", v).apply()

    /** Subtitle background opacity in percent (original app default: 65). */
    var subtitleBgOpacity: Int
        get() = prefs.getInt("sub_bg_opacity", 65)
        set(v) = prefs.edit().putInt("sub_bg_opacity", v).apply()

    /** Vertical position of the subtitle in percent of the screen height (original app default: 88). */
    var subtitleVerticalPercent: Int
        get() = prefs.getInt("sub_vertical", 88)
        set(v) = prefs.edit().putInt("sub_vertical", v).apply()

    /** Wait until the text is stable in two readings before translating (original default: on). */
    var stableWait: Boolean
        get() = prefs.getBoolean("stable_wait", true)
        set(v) = prefs.edit().putBoolean("stable_wait", v).apply()

    /** Read only the bottom subtitle area of the picture (original default area: 10%,72% to 90%,95%). */
    var roiEnabled: Boolean
        get() = prefs.getBoolean("roi_enabled", true)
        set(v) = prefs.edit().putBoolean("roi_enabled", v).apply()

    /** Subtitle text color as ARGB. Default: white. */
    var subtitleColor: Int
        get() = prefs.getInt("sub_color", 0xFFFFFFFF.toInt())
        set(v) = prefs.edit().putInt("sub_color", v).apply()

    /** Width of the subtitle box in percent of the screen width (30..100). Default 85. */
    var subtitleWidthPercent: Int
        get() = prefs.getInt("sub_width", 85)
        set(v) = prefs.edit().putInt("sub_width", v).apply()

    /** When on, the subtitle background is opaque, so the original English line is fully hidden. */
    var subtitleCover: Boolean
        get() = prefs.getBoolean("sub_cover", false)
        set(v) = prefs.edit().putBoolean("sub_cover", v).apply()

    /** Reads the Arabic translation aloud. Off by default: it is a new, optional feature. */
    var ttsEnabled: Boolean
        get() = prefs.getBoolean("tts_enabled", false)
        set(v) = prefs.edit().putBoolean("tts_enabled", v).apply()

    /** Narration speed, 0.5 (slow) .. 2.0 (fast). Default: normal speed. */
    var ttsSpeed: Float
        get() = prefs.getFloat("tts_speed", 1.0f)
        set(v) = prefs.edit().putFloat("tts_speed", v).apply()
    /**
     * Image source for the game screen. 0 = Remote Play over the network (default).
     * 1 = USB HDMI capture card (see docs/FIXES_v1.9.md for what this does and does not mean —
     * it is not a way to read the TV's own built-in HDMI ports, only a separate USB dongle).
     */
    var hdmiPort: Int
        get() = prefs.getInt("hdmi_port", 0)
        set(v) = prefs.edit().putInt("hdmi_port", v).apply()

    /** Also read the screen through Android's MediaProjection (asks for approval each time). Off by default. */
    var projectionEnabled: Boolean
        get() = prefs.getBoolean("projection_enabled", false)
        set(v) = prefs.edit().putBoolean("projection_enabled", v).apply()
}
