package com.github.cg831344.sqlfingerprint.internal;

import java.io.ByteArrayOutputStream;

/**
 * Byte-oriented versions of the Go string functions the upstream state machine
 * relies on: {@code strings.ToLower}, {@code strings.TrimSpace} and
 * {@code unicode.IsSpace}.
 *
 * <p>Everything operates on UTF-8 byte ranges so that the offsets used by the
 * state machine stay identical to Go's byte offsets.</p>
 */
public final class GoStrings {
    private GoStrings() {
    }

    /**
     * Returns the lower-case form of {@code q[from..to)} following
     * {@code strings.ToLower}. The result may be shorter than the input (for
     * example U+0130 becomes a one-byte {@code i}), exactly like Go.
     */
    static byte[] toLower(byte[] q, int from, int to) {
        int nonAscii = -1;
        for (int i = from; i < to; i++) {
            if (q[i] < 0) {
                nonAscii = i;
                break;
            }
        }
        if (nonAscii < 0) {
            byte[] out = new byte[to - from];
            for (int i = from; i < to; i++) {
                byte b = q[i];
                out[i - from] = (byte) (b >= 'A' && b <= 'Z' ? b + ('a' - 'A') : b);
            }
            return out;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(to - from);
        for (int i = from; i < to; i++) {
            if (q[i] >= 0) {
                byte b = q[i];
                out.write(b >= 'A' && b <= 'Z' ? b + ('a' - 'A') : b);
                continue;
            }
            int r = Utf8.decodeRune(q, i);
            i += Utf8.runeWidth(q, i) - 1;
            Utf8.encodeRune(out, lower(r));
        }
        return out.toByteArray();
    }

    /** {@code unicode.ToLower}: ASCII fast path, then the generated table. */
    static int lower(int r) {
        if (r < 0x80) {
            return r >= 'A' && r <= 'Z' ? r + ('a' - 'A') : r;
        }
        int[] map = GoUnicodeLower.LOWER;
        int lo = 0;
        int hi = map.length / 2 - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int cp = map[mid * 2];
            if (cp < r) {
                lo = mid + 1;
            } else if (cp > r) {
                hi = mid - 1;
            } else {
                return map[mid * 2 + 1];
            }
        }
        return r;
    }

    /** Start offset of the first non-space rune in {@code q[from..to)}. */
    static int trimSpaceStart(byte[] q, int from, int to) {
        while (from < to) {
            int r = Utf8.decodeRune(q, from);
            if (!isUnicodeSpace(r)) {
                break;
            }
            from += Utf8.runeWidth(q, from);
        }
        return from;
    }

    /** End offset (exclusive) after the last non-space rune in {@code q[from..to)}. */
    static int trimSpaceEnd(byte[] q, int from, int to) {
        while (to > from) {
            int start = to - 1;
            while (start > from && (q[start] & 0xC0) == 0x80) {
                start--;
            }
            if (!isUnicodeSpace(Utf8.decodeRune(q, start))) {
                break;
            }
            to = start;
        }
        return to;
    }

    static byte[] trimSpace(byte[] q, int from, int to) {
        int start = trimSpaceStart(q, from, to);
        int end = trimSpaceEnd(q, start, to);
        byte[] out = new byte[Math.max(0, end - start)];
        System.arraycopy(q, start, out, 0, out.length);
        return out;
    }

    /** {@code unicode.IsSpace}: the White_Space property, fixed across Unicode versions since 6.3. */
    static boolean isUnicodeSpace(int r) {
        switch (r) {
        case '\t':
        case '\n':
        case 0x000B:
        case '\f':
        case '\r':
        case ' ':
        case 0x0085:
        case 0x00A0:
        case 0x1680:
        case 0x2028:
        case 0x2029:
        case 0x202F:
        case 0x205F:
        case 0x3000:
            return true;
        default:
            return r >= 0x2000 && r <= 0x200A;
        }
    }
}
