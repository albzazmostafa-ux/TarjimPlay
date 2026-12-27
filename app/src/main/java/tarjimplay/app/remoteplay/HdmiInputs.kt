package tarjimplay.app.remoteplay

import android.content.Context
import android.content.SharedPreferences
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager

/**
 * Finds and remembers the TV's own built-in HDMI passthrough inputs via the public Android TV
 * Input Framework (TvInputManager/TvInputInfo) — the same mechanism GameTranslator's Android TV
 * app (com.gametranslator.tv.HdmiInputs, v1.0.33) uses. No special permission is needed: any app
 * can enumerate TYPE_HDMI passthrough inputs this way; whether the TV actually reports any
 * depends on the OEM's Android TV build and could not be verified without a real device.
 */
object HdmiInputs {
    private const val PREFS = "hdmi_inputs"
    private const val KEY_LAST_INPUT = "last_input_id"

    data class Choice(val port: Int, val inputId: String, val label: String)

    /** All HDMI passthrough inputs the TV currently reports, numbered 1..N by stable id order. */
    fun list(context: Context): List<Choice> {
        val manager = manager(context) ?: return emptyList()
        val inputs = manager.tvInputList
            .filter { it.type == TvInputInfo.TYPE_HDMI && it.isPassthroughInput }
            .sortedBy { it.id }
        return inputs.mapIndexed { index, info ->
            Choice(index + 1, info.id, deviceName(context, manager, info.id))
        }
    }

    /** The port number of the single currently-connected HDMI input, or 0 if none or more than one. */
    fun consolePort(context: Context): Int {
        val manager = manager(context) ?: return 0
        val inputs = list(context)
        var found = 0
        for (choice in inputs) {
            if (manager.getInputState(choice.inputId) != TvInputManager.INPUT_STATE_CONNECTED) continue
            if (found != 0) return 0
            found = choice.port
        }
        return found
    }

    /** A human-readable label for an input, preferring a name that looks like a game console's. */
    private fun deviceName(context: Context, manager: TvInputManager, inputId: String): String {
        val info = manager.tvInputList.firstOrNull { it.id == inputId }
        val custom = info?.loadCustomLabel(context)?.toString()
        val label = info?.loadLabel(context)?.toString()
        return (custom ?: label ?: inputId)
    }

    /** True if a label looks like it names a game console rather than, say, a cable box. */
    fun looksLikeConsole(label: String): Boolean {
        val lower = label.lowercase()
        return listOf("playstation", "ps5", "ps4", "xbox", "nintendo", "switch").any { it in lower }
    }

    fun remember(context: Context, inputId: String) {
        prefs(context).edit().putString(KEY_LAST_INPUT, inputId).apply()
    }

    fun forget(context: Context) {
        prefs(context).edit().remove(KEY_LAST_INPUT).apply()
    }

    fun lastRemembered(context: Context): String? = prefs(context).getString(KEY_LAST_INPUT, null)

    /** True if a remembered/any input is currently connected and present in the live list. */
    fun hasSource(context: Context, inputId: String): Boolean =
        list(context).any { it.inputId == inputId }

    private fun manager(context: Context): TvInputManager? =
        context.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
