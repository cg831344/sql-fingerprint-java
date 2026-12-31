package com.github.cg831344.sqlfingerprint.internal;

/**
 * UTF-8 helpers that mirror how the Go implementation treats a string: a byte
 * sequence that is scanned by byte offset and decoded one rune at a time.
 *
 * <p>A Java {@link String} is UTF-16 and can hold unpaired surrogates, which
 * have no UTF-8 form. The Go implementation accepts arbitrary bytes, but such
 * input cannot be represented here, so it is rejected instead of being silently
 * replaced.</p>
 */
public final class Utf8 {
    private Utf8() {
    }

    /** Unicode replacement character, used by Go for invalid byte sequences. */
    static final int RUNE_ERROR = 0xFFFD;

    /** Encodes {@code s} as UTF-8, rejecting unpaired surrogates. */
    public static byte[] encode(String s) {
        if (hasUnpairedSurrogate(s)) {
            throw new IllegalArgumentException(
                    "input contains unpaired surrogates and has no valid UTF-8 form (length " + s.length() + ")");
        }
        return s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    static String toString(byte[] bytes, int offset, int length) {
        return new String(bytes, offset, length, java.nio.charset.StandardCharsets.UTF_8);
    }

    static boolean hasUnpairedSurrogate(String s) {
        final int n = s.length();
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= n || !Character.isLowSurrogate(s.charAt(i + 1))) {
                    return true;
                }
                i++;
            } else if (Character.isLowSurrogate(c)) {
                return true;
            }
        }
        return false;
    }

    /** Width in bytes of the rune starting at {@code q[i]}, following Go's rules for invalid input. */
    static int runeWidth(byte[] q, int i) {
        int b0 = q[i] & 0xFF;
        if (b0 < 0x80) {
            return 1;
        }
        if (b0 < 0xC2) {
            return 1; // continuation byte or overlong: RuneError, width 1
        }
        if (b0 < 0xE0) {
            return 2;
        }
        if (b0 < 0xF0) {
            return 3;
        }
        if (b0 < 0xF5) {
            return 4;
        }
        return 1; // value out of range: RuneError, width 1
    }

    /** Decodes the rune starting at {@code q[i]} exactly as Go's range loop does. */
    static int decodeRune(byte[] q, int i) {
        int b0 = q[i] & 0xFF;
        if (b0 < 0x80) {
            return b0;
        }
        int width = runeWidth(q, i);
        if (width == 1) {
            return RUNE_ERROR;
        }
        int r;
        switch (width) {
        case 2:
            r = b0 & 0x1F;
            break;
        case 3:
            r = b0 & 0x0F;
            break;
        default:
            r = b0 & 0x07;
            break;
        }
        for (int k = 1; k < width; k++) {
            if (i + k >= q.length || (q[i + k] & 0xC0) != 0x80) {
                return RUNE_ERROR;
            }
            r = (r << 6) | (q[i + k] & 0x3F);
        }
        if (r > 0x10FFFF || (r >= 0xD800 && r <= 0xDFFF)) {
            return RUNE_ERROR;
        }
        return r;
    }

    /** Appends the UTF-8 encoding of {@code r} to {@code out}. */
    static void encodeRune(java.io.ByteArrayOutputStream out, int r) {
        if (r < 0x80) {
            out.write(r);
        } else if (r < 0x800) {
            out.write(0xC0 | (r >> 6));
            out.write(0x80 | (r & 0x3F));
        } else if (r < 0x10000) {
            out.write(0xE0 | (r >> 12));
            out.write(0x80 | ((r >> 6) & 0x3F));
            out.write(0x80 | (r & 0x3F));
        } else {
            out.write(0xF0 | (r >> 18));
            out.write(0x80 | ((r >> 12) & 0x3F));
            out.write(0x80 | ((r >> 6) & 0x3F));
            out.write(0x80 | (r & 0x3F));
        }
    }
}
