package tarjimplay.core;

/** Helpers for Arabic text handling: detection, diacritics, and RTL-safe output. */
public final class ArabicText {
    private static final char RLM = '\u200F';

    private ArabicText() {}

    /** True if the string contains any Arabic letter (base block, supplements, presentation forms). */
    public static boolean containsArabic(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            if (isArabicChar(s.charAt(i))) return true;
        }
        return false;
    }

    /** True if at least half of the letters in the string are Arabic. */
    public static boolean isMostlyArabic(String s) {
        if (s == null) return false;
        int arabic = 0, letters = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetter(c)) {
                letters++;
                if (isArabicChar(c)) arabic++;
            }
        }
        return letters > 0 && arabic * 2 >= letters;
    }

    /** Removes Arabic tashkeel (harakat) so that lookups ignore vowel marks. */
    public static String stripTashkeel(String s) {
        if (s == null) return null;
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean diacritic = (c >= '\u064B' && c <= '\u065F') || c == '\u0670';
            if (!diacritic) sb.append(c);
        }
        return sb.toString();
    }

    /**
     * Prefixes a right-to-left mark to text that mixes Arabic with Latin, digits or symbols,
     * so punctuation and numbers stay at the correct end of the line.
     */
    public static String rtlSafe(String s) {
        if (s == null || s.isEmpty()) return s;
        return containsArabic(s) ? RLM + s : s;
    }

    static boolean isArabicChar(char c) {
        return (c >= '\u0600' && c <= '\u06FF')
            || (c >= '\u0750' && c <= '\u077F')
            || (c >= '\u08A0' && c <= '\u08FF')
            || (c >= '\uFB50' && c <= '\uFDFF')
            || (c >= '\uFE70' && c <= '\uFEFF');
    }
}
