/*
Copyright (c) 2019, Percona LLC.
All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are met:

* Redistributions of source code must retain the above copyright notice, this
  list of conditions and the following disclaimer.

* Redistributions in binary form must reproduce the above copyright notice,
  this list of conditions and the following disclaimer in the documentation
  and/or other materials provided with the distribution.

* Neither the name of the copyright holder nor the names of its
  contributors may be used to endorse or promote products derived from
  this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE
FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
*/

package com.github.cg831344.sqlfingerprint.internal;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.BitSet;

import com.github.cg831344.sqlfingerprint.UpstreamPanicException;

/**
 * State-machine port of {@code Fingerprint} in
 * {@code github.com/percona/go-mysql/query/query.go}, version
 * {@code v0.0.0-20260721111653-2a02c0e64767}.
 *
 * <p>The Go implementation is a single pass over the query that copies most
 * bytes unchanged and only replaces numbers, quoted strings and value lists.
 * It works on byte offsets into a UTF-8 string and on decoded runes, so this
 * port does the same: the query is a {@code byte[]} and every offset is a byte
 * offset. Both public APIs share the corrected scanner.</p>
 */
public final class GoQueryFingerprint {
    // Retained state numbers match the Go scanner.
    public static final byte unknown = 0; // \S+
    public static final byte inWord = 1; // \S+
    public static final byte inNumber = 2; // [0-9a-fA-Fx.-]
    public static final byte inSpace = 3; // space, tab, \r, \n
    public static final byte inOp = 4; // [=<>!] (usually precedes a number)
    public static final byte inQuote = 6; // '...' or "..."
    public static final byte inMLC = 12; // /* comment */
    public static final byte inValues = 13; // VALUES (1), ..., (N)
    public static final byte orderBy = 15; // ORDER BY
    public static final byte onDupeKeyUpdate = 16; // ON DUPLICATE KEY UPDATE
    public static final byte inNumberInWord = 17; // e.g. db23
    public static final byte inBackticks = 18; // `table-1`

    private static final int MAX_SUBQUERY_DEPTH = 128;
    private static final byte[] VALUE_LIST_MARK = "(?+)".getBytes(StandardCharsets.UTF_8);
    private static final byte[] EMPTY_VALUE_LIST = "()".getBytes(StandardCharsets.UTF_8);

    /** State the scan ended in; callers may use it to detect unclosed constructs. */
    public byte finalState = unknown;

    // next points past the current rune or the entire construct just scanned.
    private int next;
    private byte[] q;
    private byte[] f;
    private int fi;
    private String prevWord = "";
    private int pr = 0; // previous rune
    private byte s = unknown; // current state
    private byte sqlState = unknown;
    private int parentheses;
    private BitSet orderByLevels;
    private int collectionDepth;
    private int cpFromOffset = 0;
    private boolean executableComment;
    private int depth;
    private boolean replaceNumbersInWords;
    private String earlyReturn;

    public String fingerprint(byte[] sql, boolean replaceNumbersInWords) {
        return fingerprint(sql, replaceNumbersInWords, 0);
    }

    private String fingerprint(byte[] sql, boolean replaceNumbersInWords, int depth) {
        this.depth = depth;
        // q += " " // need range to run off end of original query
        this.q = Arrays.copyOf(sql, sql.length + 1);
        this.q[sql.length] = ' ';
        this.f = new byte[this.q.length];
        this.fi = 0;
        this.prevWord = "";
        this.pr = 0;
        this.s = unknown;
        this.sqlState = unknown;
        this.parentheses = 0;
        this.orderByLevels = null;
        this.collectionDepth = 0;
        this.cpFromOffset = 0;
        this.executableComment = false;
        this.replaceNumbersInWords = replaceNumbersInWords;
        this.earlyReturn = null;

        for (int qi = 0; qi < q.length; qi = next) {
            next = qi + Utf8.runeWidth(q, qi);
            step(qi, Utf8.decodeRune(q, qi));
            if (earlyReturn != null) {
                this.finalState = s;
                return earlyReturn;
            }
        }

        // Remove trailing spaces.
        while (fi > 0 && isSpace(f[fi - 1])) {
            fi--;
        }
        this.finalState = executableComment ? inMLC : s;

        // Clean up control characters (NUL), and return the fingerprint.
        int nul = 0;
        for (int i = 0; i < fi; i++) {
            if (f[i] == 0) {
                nul++;
            }
        }
        if (nul == 0) {
            return Utf8.toString(f, 0, fi);
        }
        byte[] out = new byte[fi - nul];
        int o = 0;
        for (int i = 0; i < fi; i++) {
            if (f[i] != 0) {
                out[o++] = f[i];
            }
        }
        return Utf8.toString(out, 0, out.length);
    }

    private void step(int qi, int r) {
        int cpToOffset = cpFromOffset;
        byte[] lower = null;
        String word = null;
        boolean addSpace = false;
        if (s == inNumberInWord) {
            // Replaces number in words with ?
            // e.g. `db37` to `db?`
            // Parser can fall into inNumberInWord only if
            // option ReplaceNumbersInWords is turned on
            if (r >= '0' && r <= '9') {
                return;
            }
            append((byte) '?');
            cpFromOffset = qi;
            s = isSpace(r) ? unknown : inWord;
        } else if (s == inNumber) {
            // A sign belongs to the literal only in a decimal exponent.
            if ((r >= '0' && r <= '9') || (r >= 'a' && r <= 'f') || (r >= 'A' && r <= 'F')
                    || r == '.' || r == 'x' || r == 'X') {
                return;
            }
            if ((r == '-' || r == '+') && (q[qi - 1] == 'e' || q[qi - 1] == 'E')
                    && isDigit(q[next]) && !isHexNumber()) {
                return;
            }
            if ((r >= 'g' && r <= 'z') || (r >= 'G' && r <= 'Z') || r == '_') {
                cpToOffset = qi;
                s = inWord;
            } else {
                // 123 -> ?, 0xff -> ?, 1e-9 -> ?, etc.
                append((byte) '?');
                cpFromOffset = qi;
                cpToOffset = qi;
                s = unknown;
            }
        } else if (isSpace(r) && isSpace(pr)) {
            // Collapse a run of whitespace to the first space.
            cpFromOffset = qi + 1;
            pr = r;
            return;
        }

        if (isComment(qi)) {
            // Finish the left operand before skipping an adjacent comment.
            if (qi > cpFromOffset) {
                byte[] left = GoStrings.toLower(q, cpFromOffset, qi);
                append(left);
                prevWord = Utf8.toString(left, 0, left.length);
                if (tryList(qi)) {
                    return;
                }
            }
            skipComment(qi);
            if (next < q.length && isWordChar(q[next]) && fi > 0
                    && (isWordChar(f[fi - 1]) || f[fi - 1] == '?')) {
                append((byte) ' ');
            }
            cpFromOffset = next;
            pr = 0;
            return;
        }

        int literalLength;
        if (isDigit(r)) {
            if (s != inWord || startsValue(pr)) {
                cpToOffset = qi;
                s = inNumber;
            } else if (replaceNumbersInWords) {
                cpToOffset = qi;
                s = inNumberInWord;
            }
        } else if ((literalLength = literalKeywordLength(qi, r)) > 0) {
            if (qi > cpFromOffset) {
                append(GoStrings.toLower(q, cpFromOffset, qi));
            }
            append((byte) '?');
            next = qi + literalLength;
            cpFromOffset = next;
            s = unknown;
        } else if ((r == 'a' || r == 'A') && isSpace(pr) && orderByLevels != null && orderByLevels.get(parentheses)
                && keywordAt(qi, "asc") && (isSpace(q[qi + 3]) || q[qi + 3] == ','
                    || q[qi + 3] == ')' || q[qi + 3] == ';' || isComment(qi + 3))) {
            // ASC is the default, including immediately before a window's closing ')'.
            if (fi > 0 && isSpace(f[fi - 1])) {
                fi--;
            }
            next = qi + 3;
            cpFromOffset = next;
            s = unknown;
        } else if (isSpace(r)) {
            if (s == unknown) {
                if (fi > 0 && !isSpace(f[fi - 1])) {
                    // A space after skipping something, e.g. col = 'foo'<space>.
                    // We want only the first space; more space is handled by the
                    // space-skipping block above.
                    append((byte) ' ');
                }
                cpFromOffset = qi + 1;
            } else {
                lower = GoStrings.toLower(q, cpFromOffset, qi);
                word = Utf8.toString(lower, 0, lower.length);
                // Only match USE if it is the first word in the query, otherwise,
                // it could be a USE INDEX
                if (word.equals("use") && prevWord.isEmpty()) {
                    earlyReturn = "use ?";
                    return;
                } else if (word.equals("by") && (prevWord.equals("order") || prevWord.endsWith("(order"))) {
                    if (orderByLevels == null) {
                        orderByLevels = new BitSet();
                    }
                    orderByLevels.set(parentheses);
                } else if (prevWord.equals("key") && word.equals("update")) {
                    sqlState = onDupeKeyUpdate;
                }
                s = inSpace;
                cpToOffset = qi;
                addSpace = true;
            }
        } else if (r == '\'' || r == '"' || r == '`') {
            int end = qi;
            if (r == '\'' && (pr == 'x' || pr == 'b' || pr == 'X' || pr == 'B')
                    && (qi == 1 || !isWordChar(q[qi - 2]))) {
                end--; // hex/bit literal prefix, not the preceding column or operator
            }
            boolean closed = skipQuoted(qi, r);
            if ((!closed || r != '`') && end > cpFromOffset) {
                append(GoStrings.toLower(q, cpFromOffset, end));
            }
            if (!closed) {
                return;
            }
            if (r == '`') {
                s = inWord;
            } else {
                append((byte) '?');
                cpFromOffset = next;
                s = unknown;
            }
        } else if ((r == '+' || r == '-') && (isDigit(q[next]) || (q[next] == '.' && isDigit(q[next + 1])))
                && unarySign(qi)) {
            cpToOffset = qi;
            s = inNumber;
        } else if (r == '.' && isDigit(q[next]) && (s != inWord || startsValue(pr))) {
            cpToOffset = qi;
            s = inNumber;
        } else if (r == '=' || r == '<' || r == '>' || r == '!' || r == '+' || r == '-'
                || r == '*' || r == '/' || r == '%' || r == '|' || r == '&' || r == '^' || r == '~') {
            if (r == '/' && q[next] == '*' && q[next + 1] == '!') {
                executableComment = true;
                next = qi + 3;
                while (isDigit(q[next])) {
                    next++; // Keep the optional version immediately after /*!.
                }
            } else if (executableComment && r == '/' && pr == '*') {
                executableComment = false;
            }
            s = inOp;
        } else if (r == '(') {
            if (prevWord.equals("call") && qi > cpFromOffset) {
                // 'CALL foo(...)' -> 'call foo'
                earlyReturn = "call " + Utf8.toString(q, cpFromOffset, qi - cpFromOffset);
                return;
            }
            cpToOffset = qi;
            s = inWord;
        } else if (r == ':' && prevWord.equals("administrator")) {
            // 'administrator command: Init DB' -> unchanged (original query
            // minus the trailing space we added)
            earlyReturn = Utf8.toString(q, 0, q.length - 1);
            return;
        } else {
            s = inWord;
        }

        // Flush the pending input once, using its actual lower-case byte length.
        if (cpToOffset > cpFromOffset) {
            if (lower == null) {
                lower = GoStrings.toLower(q, cpFromOffset, cpToOffset);
            }
            prevWord = word == null ? Utf8.toString(lower, 0, lower.length) : word;
            append(lower);
            cpFromOffset = cpToOffset;
            if ((r == '(' || isSpace(r)) && tryList(qi)) {
                return;
            }
            if (addSpace) {
                append((byte) ' ');
                cpFromOffset++;
            }
        }
        if (r == '(') {
            parentheses++;
        } else if (r == ')' && parentheses > 0) {
            if (orderByLevels != null) {
                orderByLevels.clear(parentheses);
            }
            parentheses--;
        } else if (r == '[' || r == '{') {
            collectionDepth++;
        } else if ((r == ']' || r == '}') && collectionDepth > 0) {
            collectionDepth--;
        } else if (r == ';') {
            orderByLevels = null;
            sqlState = unknown;
        }
        pr = r;
    }

    private boolean startsValue(int r) {
        // A colon separates map entries and slice bounds, but can also introduce a bind parameter.
        return r == '(' || r == ',' || r == '[' || r == '{' || (r == ':' && collectionDepth > 0);
    }

    private int literalKeywordLength(int qi, int r) {
        boolean boundary = (isSpace(pr) || pr == 0) && qi == cpFromOffset;
        if (r == 'n' || r == 'N') {
            boolean value = s == inOp || startsValue(pr)
                    || (boundary && !prevWord.equals("is") && !prevWord.equals("not"));
            return value && keywordAt(qi, "null") ? 4 : 0;
        }
        // Bind booleans used as collection elements or function arguments.
        // Keep predicate keywords such as IS TRUE, IS FALSE and ON TRUE.
        if ((r != 't' && r != 'T' && r != 'f' && r != 'F') || (parentheses == 0 && collectionDepth == 0)) {
            return 0;
        }
        if (!startsValue(pr)) {
            if (!boundary) {
                return 0;
            }
            int left = fi - 1;
            while (left >= 0 && isSpace(f[left])) {
                left--;
            }
            if (left < 0 || !startsValue(f[left])) {
                return 0;
            }
        }
        String keyword = r == 't' || r == 'T' ? "true" : "false";
        if (!keywordAt(qi, keyword)) {
            return 0;
        }
        byte end = q[skipSpaces(qi + keyword.length())];
        return end == ',' || end == ')' || end == ']' || end == '}' || end == ':' ? keyword.length() : 0;
    }

    // The caller establishes the left boundary. Don't match WITHIN or SELECTIVE.
    private boolean keywordAt(int start, String keyword) {
        int end = start + keyword.length();
        if (end >= q.length || isWordChar(q[end])) {
            return false;
        }
        for (int i = 0; i < keyword.length(); i++) {
            if (GoStrings.lower(q[start + i]) != keyword.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isDigit(int r) {
        return r >= '0' && r <= '9';
    }

    private static boolean isWordChar(int r) {
        return isDigit(r) || (r >= 'a' && r <= 'z') || (r >= 'A' && r <= 'Z')
                || r == '_' || r == '$' || r < 0;
    }

    private boolean isHexNumber() {
        int i = cpFromOffset;
        if (q[i] == '-' || q[i] == '+') {
            i++;
        }
        return q[i] == '0' && (q[i + 1] == 'x' || q[i + 1] == 'X');
    }

    // For "a -1" the sign is binary. For "a = -1" or "select -1" it is unary.
    private boolean unarySign(int qi) {
        if (s == inOp || qi == 0 || startsValue(pr)) {
            return true;
        }
        if (!isSpace(pr) && pr != 0) {
            return false;
        }
        int i = fi - 1;
        while (i >= 0 && isSpace(f[i])) {
            i--;
        }
        if (i < 0 || (!isWordChar(f[i]) && f[i] != ')' && f[i] != ']' && f[i] != '`' && f[i] != '?')) {
            return true;
        }
        return isWordChar(f[i]) && wordIn(prevWord, "select", "where", "when", "then", "else", "and", "or",
                "between", "by", "return", "limit", "offset", "as", "distinct", "interval",
                "like", "in", "not", "mod", "div", "case");
    }

    // q ends with a sentinel space. Do not skip past it.
    private int skipSpaces(int i) {
        while (i < q.length - 1 && isSpace(q[i])) {
            i++;
        }
        return i;
    }

    private boolean skipQuoted(int start, int quote) {
        for (int i = start + 1; i < q.length - 1; i++) {
            if (q[i] == '\\') {
                i++;
            } else if (q[i] == quote) {
                if (q[i + 1] == quote) {
                    i++; // SQL doubles a delimiter to escape it
                } else {
                    next = i + 1;
                    return true;
                }
            }
        }
        next = q.length;
        s = quote == '`' ? inBackticks : inQuote;
        return false;
    }

    private boolean isComment(int i) {
        return q[i] == '#' || (q[i] == '-' && q[i + 1] == '-' && isSpace(q[i + 2]))
                || (q[i] == '/' && q[i + 1] == '*' && q[i + 2] != '!');
    }

    private void skipComment(int i) {
        next = commentEnd(i);
        s = q[i] == '/' && next == q.length ? inMLC : unknown;
    }

    private int commentEnd(int i) {
        if (q[i] == '/') {
            for (i += 2; i < q.length - 1; i++) {
                if (q[i] == '*' && q[i + 1] == '/') {
                    return i + 2;
                }
            }
            return q.length;
        }
        while (i < q.length && q[i] != '\n' && q[i] != '\r') {
            i++;
        }
        if (i < q.length && q[i] == '\r' && q[i + 1] == '\n') {
            i++;
        }
        return i < q.length ? i + 1 : i;
    }

    // Look ahead without consuming comments if there is no list.
    private boolean tryList(int offset) {
        if (sqlState == onDupeKeyUpdate
                || !(prevWord.equals("in") || prevWord.equals("value") || prevWord.equals("values"))) {
            return false;
        }
        int open = skipListTrivia(offset);
        if (open >= q.length || q[open] != '(') {
            return false;
        }
        scanList(open, !prevWord.equals("in"));
        cpFromOffset = next;
        pr = ')';
        return true;
    }

    private int skipListTrivia(int offset) {
        int i = skipSpaces(offset);
        while (i < q.length && isComment(i)) {
            i = skipSpaces(commentEnd(i));
        }
        return i;
    }

    // Skip complete rows, but never swallow a comma after an IN predicate.
    private void scanList(int open, boolean values) {
        int nesting = 1;
        boolean containsQuery = false;
        boolean afterOpen = true;
        for (int i = open + 1; i < q.length - 1; i++) {
            byte c = q[i];
            if (isComment(i)) {
                skipComment(i);
                if (s == inMLC) {
                    return;
                }
                i = next - 1;
                continue;
            }
            // Check the first token of each parenthesized expression. A scalar
            // subquery may be inside an extra pair of parentheses or a later row.
            if (afterOpen && !containsQuery) {
                if (GoStrings.isUnicodeSpace(Utf8.decodeRune(q, i))) {
                    i += Utf8.runeWidth(q, i) - 1;
                    continue;
                }
                containsQuery = keywordAt(i, "select") || keywordAt(i, "with");
            }
            afterOpen = c == '(';
            if (c == '\'' || c == '"' || c == '`') {
                if (!skipQuoted(i, c)) {
                    return;
                }
                i = next - 1;
            } else if (c == '(') {
                nesting++;
            } else if (c == ')' && --nesting == 0) {
                int comma = values ? skipListTrivia(i + 1) : i;
                if (values && comma < q.length && q[comma] == ',') {
                    int row = skipListTrivia(comma + 1);
                    if (row < q.length && q[row] == '(') {
                        nesting = 1;
                        afterOpen = true;
                        i = row;
                        continue;
                    }
                }
                if (containsQuery) {
                    appendSubquery(open + 1, i);
                } else {
                    append(i == open + 1 ? EMPTY_VALUE_LIST : VALUE_LIST_MARK);
                }
                s = unknown;
                next = i + 1;
                return;
            }
        }
        s = inValues;
        next = q.length;
    }

    private void appendSubquery(int from, int to) {
        if (depth >= MAX_SUBQUERY_DEPTH) {
            throw new UpstreamPanicException("subquery nesting exceeds " + MAX_SUBQUERY_DEPTH + " levels");
        }
        String sub = new GoQueryFingerprint().fingerprint(Arrays.copyOfRange(q, from, to),
                replaceNumbersInWords, depth + 1);
        append((byte) '(');
        append(sub.getBytes(StandardCharsets.UTF_8));
        append((byte) ')');
    }

    private void ensureCapacity(int size) {
        if (size > f.length) {
            f = Arrays.copyOf(f, Math.max(size, f.length + (f.length >> 1)));
        }
    }

    private void append(byte value) {
        ensureCapacity(fi + 1);
        f[fi++] = value;
    }

    private void append(byte[] bytes) {
        ensureCapacity(fi + bytes.length);
        System.arraycopy(bytes, 0, f, fi, bytes.length);
        fi += bytes.length;
    }

    private static boolean wordIn(String word, String... words) {
        for (String w : words) {
            if (word.equals(w)) {
                return true;
            }
        }
        return false;
    }

    static boolean isSpace(int r) {
        return r == 0x20 || r == 0x09 || r == 0x0D || r == 0x0A;
    }
}
