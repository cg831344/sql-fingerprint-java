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
 * offset. Nothing is trimmed, reformatted or otherwise normalised beyond what
 * the upstream code does.</p>
 *
 * <p>The output buffer has the same size as in Go (query length plus the
 * appended space). Go panics with an index-out-of-range error when a write
 * would cross that boundary; the same situation is reported here with
 * {@link UpstreamPanicException} instead of a silently truncated result.</p>
 *
 * <p>The two {@link Rules} switches are the only places where behaviour can
 * differ from upstream. They are both off for the Percona-compatible default;
 * {@code STARROCKS_V1} turns them on.</p>
 */
public final class GoQueryFingerprint {
    /** Rule switches that are off for the Percona-compatible algorithm. */
    public static final class Rules {
        /** Keep {@code ->} and {@code ->>} as one operator instead of dropping the dash. */
        final boolean preserveArrow;
        /** Treat {@code [} like {@code (} and {@code ,} as the start of a number. */
        final boolean bracketStartsNumber;

        public Rules(boolean preserveArrow, boolean bracketStartsNumber) {
            this.preserveArrow = preserveArrow;
            this.bracketStartsNumber = bracketStartsNumber;
        }

        public static final Rules PERCONA = new Rules(false, false);
        public static final Rules STARROCKS = new Rules(true, true);
    }

    // Parser states, same order and values as the Go constants.
    public static final byte unknown = 0; // \S+
    public static final byte inWord = 1; // \S+
    public static final byte inNumber = 2; // [0-9a-fA-Fx.-]
    public static final byte inSpace = 3; // space, tab, \r, \n
    public static final byte inOp = 4; // [=<>!] (usually precedes a number)
    public static final byte opOrNumber = 5; // + in 2 + 2 or +3e-9
    public static final byte inQuote = 6; // '...' or "..."
    public static final byte subOrOLC = 7; // - or start of -- comment
    public static final byte inDash = 8; // -- begins a one-line comment if followed by space
    public static final byte inOLC = 9; // -- comment (at least one space after dash is required)
    public static final byte divOrMLC = 10; // / operator or start of /* comment */
    public static final byte mlcOrMySQLCode = 11; // /* comment */ or /*! MySQL-specific code */
    public static final byte inMLC = 12; // /* comment */
    public static final byte inValues = 13; // VALUES (1), ..., (N)
    public static final byte moreValuesOrUnknown = 14; // , (2nd+) or ON DUPLICATE KEY or end of query
    public static final byte orderBy = 15; // ORDER BY
    public static final byte onDupeKeyUpdate = 16; // ON DUPLICATE KEY UPDATE
    public static final byte inNumberInWord = 17; // e.g. db23
    public static final byte inBackticks = 18; // `table-1`
    public static final byte inMySQLCode = 19; // /*! MySQL-specific code */

    private static final byte[] VALUE_LIST_MARK = "(?+)".getBytes(StandardCharsets.UTF_8);
    private static final byte[] EMPTY_VALUE_LIST = "()".getBytes(StandardCharsets.UTF_8);
    private static final byte[] SELECT_PREFIX = "select".getBytes(StandardCharsets.UTF_8);

    /** State the scan ended in; callers may use it to detect unclosed constructs. */
    public byte finalState = unknown;

    // Per-call state. A new instance is used for every (including recursive) call,
    // matching Go's local variables.
    private byte[] q;
    private byte[] f;
    private int fi;
    private String prevWord = "";
    private int pr = 0; // previous rune
    private byte s = unknown; // current state
    private byte sqlState = unknown;
    private int quoteChar = 0;
    private int cpFromOffset = 0;
    private int cpToOffset = 0;
    private boolean addSpace = false;
    private boolean escape = false;
    private int parOpen = 0;
    private int parOpenTotal = 0;
    private int valueNo = 0;
    private int firstPar = 0;
    private boolean replaceNumbersInWords;
    private Rules rules;
    private String earlyReturn;

    /** Equivalent of Go {@code query.Fingerprint(q)} with the switch passed per call. */
    public String fingerprint(byte[] sql, boolean replaceNumbersInWords, Rules rules) {
        // q += " " // need range to run off end of original query
        this.q = Arrays.copyOf(sql, sql.length + 1);
        this.q[sql.length] = ' ';
        this.f = new byte[this.q.length];
        this.fi = 0;
        this.prevWord = "";
        this.pr = 0;
        this.s = unknown;
        this.sqlState = unknown;
        this.quoteChar = 0;
        this.cpFromOffset = 0;
        this.cpToOffset = 0;
        this.addSpace = false;
        this.escape = false;
        this.parOpen = 0;
        this.parOpenTotal = 0;
        this.valueNo = 0;
        this.firstPar = 0;
        this.replaceNumbersInWords = replaceNumbersInWords;
        this.rules = rules;
        this.earlyReturn = null;

        for (int qi = 0; qi < q.length; qi += Utf8.runeWidth(q, qi)) {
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
        this.finalState = s;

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

    /** Processes one rune. Every {@code return} corresponds to a {@code continue} in Go. */
    private void step(int qi, int r) {
        /**
         * 1. Skip parts of the query for certain states.
         */

        if (s == inQuote) {
            // We're in a 'quoted value' or "quoted value".  The quoted value
            // ends at the first non-escaped matching quote character (' or ").
            if (r != quoteChar) {
                // The only char inside a quoted value we need to track is \,
                // the escape char.  This allows us to tell that the 2nd ' in
                // '\'' is escaped, not the ending quote char.
                if (escape) {
                    escape = false;
                } else if (r == '\\') {
                    escape = true;
                }
            } else if (escape) {
                // \' or \"
                escape = false;
            } else {
                // 'foo' -> ?
                // "foo" -> ?
                escape = false;

                // qi = the closing quote char, so +1 to ensure we don't copy
                // anything before this, i.e. quoted value is done, move on.
                cpFromOffset = qi + 1;

                if (sqlState == inValues) {
                    // ('Hello world!', ...) -> VALUES (, ...)
                    // The inValues state uses this state to skip quoted values,
                    // so we don't replace them with ?; the inValues blocks will
                    // replace the entire value list with ?+.
                    s = inValues;
                } else {
                    put(fi++, (byte) '?');
                    s = unknown;
                }
            }
            return;
        } else if (s == inBackticks) {
            if (r != '`') {
                if (escape) {
                    escape = false;
                } else if (r == '\\') {
                    escape = true;
                }
            } else if (escape) {
                // \`
                escape = false;
            } else {
                escape = false;

                // qi = the closing backtick, so +1 to ensure we don't copy
                // anything before this, i.e. quoted value is done, move on.
                cpToOffset = qi + 1;

                s = inWord;
            }
            return;
        } else if (s == inNumberInWord) {
            // Replaces number in words with ?
            // e.g. `db37` to `db?`
            // Parser can fall into inNumberInWord only if
            // option ReplaceNumbersInWords is turned on
            if (r >= '0' && r <= '9') {
                return;
            }
            // 123 -> ?, 0xff -> ?, 1e-9 -> ?, etc.
            put(fi++, (byte) '?');
            cpFromOffset = qi;
            if (isSpace(r)) {
                s = unknown;
            } else {
                s = inWord;
            }
        } else if (s == inNumber) {
            // We're in a number which can be something simple like 123 or
            // something trickier like 1e-9 or 0xFF.  The pathological case is
            // like 12ff: this is valid hex number and a valid ident (e.g. table
            // name).  We can't detect this; the best we can do is realize that
            // 12ffz is not a number because of the z.
            if ((r >= '0' && r <= '9') || (r >= 'a' && r <= 'f') || (r >= 'A' && r <= 'F') || r == '.' || r == 'x'
                    || r == '-') {
                return;
            }
            if ((r >= 'g' && r <= 'z') || (r >= 'G' && r <= 'Z') || r == '_') {
                cpToOffset = qi;
                s = inWord;
            } else if (sqlState == inMySQLCode) {
                // If we are in /*![version] ... */, keep the version number
                cpToOffset = qi;
                s = inWord;
                sqlState = unknown;
            } else {
                // 123 -> ?, 0xff -> ?, 1e-9 -> ?, etc.
                put(fi++, (byte) '?');
                cpFromOffset = qi;
                cpToOffset = qi;
                s = unknown;
            }
        } else if (s == inValues) {
            // We're in the (val1),...,(valN) after IN or VALUE[S].  A single
            // () value ends when the parenthesis are balanced, but...
            if (r == ')') {
                parOpen--;
                parOpenTotal++;
            } else if (r == '(') {
                parOpen++;
                if (parOpen == 1) {
                    firstPar = qi;
                }
            } else if (r == '\'' || r == '"') {
                // VALUES ('Hello world!') -> enter inQuote state to skip
                // the quoted value so ')' in 'This ) is a trick' doesn't
                // balance an outer parenthesis.
                s = inQuote;
                quoteChar = r;
                return;
            } else if (isSpace(r)) {
                return;
            }
            if (parOpen > 0) {
                // Parenthesis are not balanced yet; i.e. haven't reached
                // closing ) for this value.
                return;
            }
            if (parOpenTotal == 0) {
                // SELECT value FROM t
                s = inWord;
                return;
            }
            // (<anything>) -> (?+) only for first value, but check for subqueries
            valueNo++;
            if (valueNo == 1) {
                if (qi - firstPar > 1) {
                    // Check if this is a subquery by looking for SELECT keyword
                    byte[] trimmed = GoStrings.trimSpace(q, firstPar + 1, qi);
                    byte[] content = GoStrings.toLower(trimmed, 0, trimmed.length);
                    if (startsWith(content, SELECT_PREFIX)) {
                        // This is a subquery, fingerprint it recursively
                        byte[] sub = slice(firstPar + 1, qi);
                        String subqueryFingerprint = new GoQueryFingerprint().fingerprint(sub, replaceNumbersInWords,
                                rules);
                        byte[] subqueryResult = ("(" + subqueryFingerprint + ")").getBytes(StandardCharsets.UTF_8);
                        copy(fi, subqueryResult, subqueryResult.length);
                        fi += subqueryResult.length;
                    } else {
                        // Regular value list
                        copy(fi, VALUE_LIST_MARK, 4);
                        fi += 4;
                    }
                } else {
                    // INSERT INTO t VALUES ()
                    copy(fi, EMPTY_VALUE_LIST, 2);
                    fi += 2;
                }
                firstPar = 0;
            }
            // ... the difficult part is that there may be other values, e.g.
            // (1), (2), (3).  So we enter the following state.  The values list
            // ends when the next char is not a comma.
            s = moreValuesOrUnknown;
            pr = r;
            cpFromOffset = qi + 1;
            parOpenTotal = 0;
            return;
        } else if (s == inMLC) {
            // We're in a /* mutli-line comments */.  Skip and ignore it all.
            if (pr == '*' && r == '/') {
                // /* foo */ -> (nothing)
                s = unknown;
            } else {
                pr = r;
            }
            return;
        } else if (s == mlcOrMySQLCode) {
            // We're at the start of either a /* multi-line comment */ or some
            // /*![version] some MySQL-specific code */.  The ! after the /*
            // determines which one.
            if (r != '!') {
                pr = r;
                s = inMLC;
                return;
            }
            // /*![version] SQL_NO_CACHE */ -> /*![version] SQL_NO_CACHE */ (no change)
            s = inWord;
            sqlState = inMySQLCode;
        } else if (s == inOLC) {
            // We're in a -- one line comment.  A space after -- is required.
            // It ends at the end of the line, but there can be more query after
            // it like:
            //   SELECT * -- comment
            //   FROM t
            // is really "SELECT * FROM t".
            if (r == 0x0A) { // newline
                s = unknown;
            }
            return;
        } else if (isSpace(r) && isSpace(pr)) {
            // All space is collapsed into a single space, so if this char is
            // a space and the previous was too, then skip the extra space.
            // +1 here ensures we actually skip the extra space in certain
            // cases like "select \n-- bar\n foo".  See query.go for the worked
            // example.
            cpFromOffset = qi + 1;
            pr = r;
            return;
        }

        /**
         * 2. Change state based on rune and current state.
         */

        if (r >= 0x30 && r <= 0x39) { // 0-9
            switch (s) {
            case opOrNumber:
                cpToOffset = qi - 1;
                s = inNumber;
                break;
            case inOp:
                cpToOffset = qi;
                s = inNumber;
                break;
            case inWord:
                if (pr == '(') {
                    cpToOffset = qi;
                    s = inNumber;
                } else if (pr == ',') {
                    // foo,4 -- 4 may be a number literal or a word/ident
                    s = inNumber;
                    cpToOffset = qi;
                } else if (rules.bracketStartsNumber && pr == '[') {
                    // STARROCKS_V1: the first element of an array literal is a
                    // value like any other element.
                    s = inNumber;
                    cpToOffset = qi;
                } else if (replaceNumbersInWords) {
                    s = inNumberInWord;
                    cpToOffset = qi;
                }
                break;
            default:
                s = inNumber;
                cpToOffset = qi;
                break;
            }
        } else if (isSpace(r)) {
            if (s == unknown) {
                if (fi > 0 && !isSpace(f[fi - 1])) {
                    // A space after skipping something, e.g. col = 'foo'<space>.
                    // We want only the first space; more space is handled by the
                    // space-skipping block above.
                    put(fi++, (byte) ' ');
                }
                cpFromOffset = qi + 1;
            } else if (s == inDash) {
                s = inOLC;
                if (cpToOffset > 2) {
                    cpToOffset = qi - 2;
                }
            } else if (s == moreValuesOrUnknown) {
                if (valueNo == 1) {
                    put(fi++, (byte) ' ');
                }
            } else {
                byte[] wordBytes = GoStrings.toLower(q, cpFromOffset, qi);
                String word = Utf8.toString(wordBytes, 0, wordBytes.length);
                // Only match USE if it is the first word in the query, otherwise,
                // it could be a USE INDEX
                if (word.equals("use") && prevWord.isEmpty()) {
                    earlyReturn = "use ?";
                    return;
                } else if ((word.equals("null") && !prevWord.equals("is") && !prevWord.equals("not"))
                        || word.equals("null,")) {
                    // NULL as value
                    put(fi++, (byte) '?');
                    if (word.charAt(word.length() - 1) == ',') {
                        put(fi++, (byte) ',');
                    }
                    put(fi++, (byte) ' ');
                    cpFromOffset = qi + 1;
                } else if (prevWord.equals("order") && word.equals("by")) {
                    sqlState = orderBy;
                } else if (sqlState == orderBy && wordIn(word, "asc", "asc,", "asc ")) {
                    cpFromOffset = qi;
                    if (word.charAt(word.length() - 1) == ',') {
                        fi--;
                        put(fi, (byte) ',');
                        put(fi + 1, (byte) ' ');
                        fi += 2;
                    }
                } else if (prevWord.equals("key") && word.equals("update")) {
                    sqlState = onDupeKeyUpdate;
                }
                s = inSpace;
                cpToOffset = qi;
                addSpace = true;
            }
        } else if (r == '\'' || r == '"') {
            if (pr != '\\') {
                if (s != inQuote) {
                    s = inQuote;
                    quoteChar = r;
                    cpToOffset = qi;
                    if (pr == 'x' || pr == 'b') {
                        // We're at the first quote char of x'0F'
                        // (or b'0101', etc.), so -2 for the quote char and
                        // the x or b char to copy anything before and up to
                        // this value.
                        cpToOffset = -2;
                    }
                }
            }
        } else if (r == '`') {
            if (pr != '\\') {
                if (s != inBackticks) {
                    s = inBackticks;
                }
            }
        } else if (r == '=' || r == '<' || r == '>' || r == '!') {
            if (s != inWord && s != inOp) {
                cpFromOffset = qi;
            }
            s = inOp;
        } else if (r == '/') {
            s = divOrMLC;
        } else if (r == '*' && s == divOrMLC) {
            s = mlcOrMySQLCode;
        } else if (r == '+') {
            s = opOrNumber;
        } else if (r == '-') {
            if (pr == '-') {
                s = inDash;
            } else if (rules.preserveArrow && qi + 1 < q.length && q[qi + 1] == '>') {
                // STARROCKS_V1: '->' and '->>' are kept as one operator. Upstream
                // enters opOrNumber here, and the following '>' then resets
                // cpFromOffset, which drops the dash. Staying in the operator
                // state keeps the dash inside the pending copy range. Strings,
                // backtick identifiers and comments never reach this branch.
                s = inOp;
            } else {
                s = opOrNumber;
            }
        } else if (r == '.') {
            if (s == inNumber || s == inOp) {
                s = inNumber;
                cpToOffset = qi;
            }
        } else if (r == '(') {
            if (prevWord.equals("call")) {
                // 'CALL foo(...)' -> 'call foo'
                earlyReturn = "call " + Utf8.toString(slice(cpFromOffset, qi), 0, qi - cpFromOffset);
                return;
            } else if (sqlState != onDupeKeyUpdate && (((s == inSpace || s == moreValuesOrUnknown)
                    && (prevWord.equals("value") || prevWord.equals("values") || prevWord.equals("in")))
                    || wordIn(q, cpFromOffset, qi, "value", "values", "in"))) {
                // VALUE(, VALUE (, VALUES(, VALUES (, IN(, or IN(
                // but not after ON DUPLICATE KEY UPDATE
                s = inValues;
                sqlState = inValues;
                parOpen = 1;
                firstPar = qi;
                if (valueNo == 0) {
                    cpToOffset = qi;
                }
            } else if (s != inWord) {
                valueNo = 0;
                cpFromOffset = qi;
                s = inWord;
            }
        } else if (r == ',' && s == moreValuesOrUnknown) {
            // More values
        } else if (r == ':' && prevWord.equals("administrator")) {
            // 'administrator command: Init DB' -> unchanged (original query
            // minus the trailing space we added)
            earlyReturn = Utf8.toString(q, 0, q.length - 1);
            return;
        } else if (r == '#') {
            addSpace = false;
            s = inOLC;
        } else {
            if (s != inWord && s != inOp) {
                // If in a word or operator then keep copying the query, else
                // previous chars were being ignored for some reason, but now
                // we should start copying again, so set cpFromOffset.
                valueNo = 0;
                cpFromOffset = qi;

                if (sqlState == inValues) {
                    // Values are comma-separated, so the first random char
                    // marks the end of the VALUE() or IN() list.
                    sqlState = unknown;
                }
            }
            s = inWord;
        }

        /**
         * 3. Copy a slice of the query into the fingerprint.
         */

        if (cpToOffset > cpFromOffset) {
            int l = cpToOffset - cpFromOffset;
            byte[] lower = GoStrings.toLower(q, cpFromOffset, cpToOffset);
            prevWord = Utf8.toString(lower, 0, lower.length);
            copy(fi, lower, l);
            fi += l;
            cpFromOffset = cpToOffset;
            if (wordIn(prevWord, "in", "value", "values") && sqlState != onDupeKeyUpdate) {
                addSpace = false;
                // Only enter the value-list state if the keyword actually opens a
                // value list (i.e. it is followed by a parenthesis).
                if (r == '(' || (isSpace(r) && qi + 1 < q.length && (q[qi + 1] == '(' || q[qi + 1] == ' '))) {
                    // IN ()     -> in(?+)
                    // VALUES () -> values(?+)
                    s = inValues;
                    sqlState = inValues;
                } else {
                    put(fi++, (byte) ' ');
                    cpFromOffset++;
                }
            } else if (addSpace) {
                put(fi++, (byte) ' ');
                cpFromOffset++;
                addSpace = false;
            }
        }
        pr = r;
    }

    // Mirrors of the Go operations that can fail: f[fi] = c, copy(f[fi:fi+n], src)
    // and q[from:to]. Go panics on each of them; the port reports the same condition.

    private void put(int index, byte value) {
        if (index < 0 || index >= f.length) {
            throw new UpstreamPanicException("index out of range [" + index + "] with length " + f.length);
        }
        f[index] = value;
    }

    private void copy(int index, byte[] src, int n) {
        if (index < 0 || index + n > f.length) {
            throw new UpstreamPanicException(
                    "slice bounds out of range [:" + (index + n) + "] with capacity " + f.length);
        }
        System.arraycopy(src, 0, f, index, Math.min(n, src.length));
    }

    private byte[] slice(int from, int to) {
        if (from < 0 || from > to || to > q.length) {
            throw new UpstreamPanicException("slice bounds out of range [" + from + ":" + to + "]");
        }
        return Arrays.copyOfRange(q, from, to);
    }

    private static boolean startsWith(byte[] bytes, byte[] prefix) {
        if (bytes.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (bytes[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean wordIn(String word, String... words) {
        for (String w : words) {
            if (word.equals(w)) {
                return true;
            }
        }
        return false;
    }

    private static boolean wordIn(byte[] q, int from, int to, String... words) {
        byte[] lower = GoStrings.toLower(q, from, to);
        return wordIn(Utf8.toString(lower, 0, lower.length), words);
    }

    static boolean isSpace(int r) {
        return r == 0x20 || r == 0x09 || r == 0x0D || r == 0x0A;
    }
}
