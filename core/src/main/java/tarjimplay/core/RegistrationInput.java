package tarjimplay.core;

import java.util.OptionalInt;

/** Validation of what the user types on the registration screen. */
public final class RegistrationInput {
    private RegistrationInput() {}

    /** PIN shown by the console under Remote Play > Link Device: exactly 8 digits. */
    public static OptionalInt parsePin(String text) {
        if (text == null) return OptionalInt.empty();
        String t = toAsciiDigits(text.strip());
        if (t.length() != 8) return OptionalInt.empty();
        for (int i = 0; i < t.length(); i++) {
            if (t.charAt(i) < '0' || t.charAt(i) > '9') return OptionalInt.empty();
        }
        return OptionalInt.of(Integer.parseInt(t));
    }

    /**
     * Cleans a pasted PSN account ID in base64: removes spaces and line breaks, keeps '=' padding.
     * Returns null if it contains characters that cannot be base64.
     * An 8-byte account ID is 12 base64 characters with one '=' at the end.
     */
    public static String cleanAccountId(String text) {
        if (text == null) return null;
        String t = text.replaceAll("\\s+", "");
        if (t.isEmpty()) return null;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            boolean ok = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '+' || c == '/' || c == '=';
            if (!ok) return null;
        }
        return t;
    }

    /** A dotted IPv4 address such as 192.168.1.20. */
    public static boolean isIpv4(String text) {
        if (text == null) return false;
        String[] parts = text.strip().split("\\.", -1);
        if (parts.length != 4) return false;
        for (String p : parts) {
            if (p.isEmpty() || p.length() > 3) return false;
            for (int i = 0; i < p.length(); i++) {
                if (p.charAt(i) < '0' || p.charAt(i) > '9') return false;
            }
            if (Integer.parseInt(p) > 255) return false;
        }
        return true;
    }

    /** Converts Arabic-Indic and Persian digits to ASCII, since users may type with an Arabic keyboard. */
    static String toAsciiDigits(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '\u0660' && c <= '\u0669') sb.append((char) ('0' + (c - '\u0660')));
            else if (c >= '\u06F0' && c <= '\u06F9') sb.append((char) ('0' + (c - '\u06F0')));
            else sb.append(c);
        }
        return sb.toString();
    }
}
