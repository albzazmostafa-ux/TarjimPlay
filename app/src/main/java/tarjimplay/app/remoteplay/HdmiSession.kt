package tarjimplay.app.remoteplay

/**
 * Small state holder for which HDMI input is tuned and whether the screen is currently in the
 * foreground — mirrors GameTranslator's HdmiSession (input/open/background fields), so retuning
 * and pausing follow the same rules: only retune when the wanted input actually changes, and
 * mark the session as backgrounded rather than tearing it down on a brief pause.
 */
class HdmiSession {
    var input: String? = null
        private set
    var open: Boolean = false
        private set
    var background: Boolean = false
        private set

    /** True if [newInput] differs from what is already tuned, so a retune is actually needed. */
    fun canRetune(newInput: String): Boolean = input != newInput

    /** Records the tuned input and marks the session open. True if this is a real change. */
    fun want(newInput: String): Boolean {
        val changed = canRetune(newInput)
        input = newInput
        open = true
        return changed
    }

    fun toBackground(): Boolean {
        val was = background
        background = true
        return was != background
    }

    /** Returns the input that should be re-tuned now that the screen is foregrounded again. */
    fun toForeground(): String? {
        background = false
        return if (open) input else null
    }

    fun clear() {
        input = null
        open = false
        background = false
    }
}
