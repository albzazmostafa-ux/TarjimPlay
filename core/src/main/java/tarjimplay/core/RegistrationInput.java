package tarjimplay.core;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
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

    /**
     * Turns a PSN account ID into the 8 bytes the console needs. Accepts base64 (about 12 characters,
     * usually ending with '=') or the same ID written as a decimal number. Returns null if invalid.
     */
    public static byte[] accountIdBytes(String text) {
        String t = cleanAccountId(toAsciiDigits(text == null ? "" : text));
        if (t == null) return null;
        boolean digitsOnly = true;
        for (int i = 0; i < t.length(); i++) {
            if (t.charAt(i) < '0' || t.charAt(i) > '9') {
                digitsOnly = false;
                break;
            }
        }
        if (digitsOnly) return decimalToBytes(t);
        byte[] decoded = decodeBase64(t);
        return decoded != null && decoded.length == 8 ? decoded : null;
    }

    private static byte[] decimalToBytes(String digits) {
        if (digits.length() > 20) return null;
        BigInteger value = new BigInteger(digits);
        if (value.bitLength() > 64) return null;
        byte[] out = new byte[8];
        for (int i = 0; i < 8; i++) {
            out[i] = value.shiftRight(8 * i).and(BigInteger.valueOf(0xFF)).byteValue();
        }
        return out;
    }

    private static byte[] decodeBase64(String input) {
        String t = input.replace('-', '+').replace('_', '/');
        int end = t.length();
        while (end > 0 && t.charAt(end - 1) == '=') end--;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int acc = 0;
        int bits = 0;
        for (int i = 0; i < end; i++) {
            int v = base64Value(t.charAt(i));
            if (v < 0) return null;
            acc = (acc << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out.write((acc >> bits) & 0xFF);
                acc &= (1 << bits) - 1;
            }
        }
        return out.toByteArray();
    }

    private static int base64Value(char c) {
        if (c >= 'A' && c <= 'Z') return c - 'A';
        if (c >= 'a' && c <= 'z') return c - 'a' + 26;
        if (c >= '0' && c <= '9') return c - '0' + 52;
        if (c == '+') return 62;
        if (c == '/') return 63;
        return -1;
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
