package tarjimplay.app.translate

/**
 * Translates one line into Arabic. Implementations must work offline once models are installed.
 * Cloud translation is not allowed in this project.
 */
interface Translator {
    /** Calls onResult with the translation, or null when the line cannot be translated. */
    fun translate(text: String, onResult: (String?) -> Unit)
    fun close()
}
