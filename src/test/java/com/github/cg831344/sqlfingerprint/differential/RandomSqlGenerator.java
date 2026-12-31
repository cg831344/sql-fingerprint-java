package com.github.cg831344.sqlfingerprint.differential;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Deterministic generator of synthetic SQL inputs for the Go-vs-Java
 * differential test. The seed is fixed so a corpus can be reproduced exactly.
 *
 * <p>The generator deliberately mixes constructs the state machine is sensitive
 * to: numbers in every form, quoted strings with escapes, backtick identifiers,
 * every comment style, IN/VALUES lists with and without spaces, array literals,
 * lambda arrows, nested subqueries, Unicode text, whitespace variants and
 * malformed or truncated statements.</p>
 */
public final class RandomSqlGenerator {
    /** Fixed seed; change only together with a documented reason. */
    public static final long SEED = 20260721L;

    private static final String[] KEYWORDS = {
            "SELECT", "select", "FROM", "from", "WHERE", "where", "INSERT INTO", "insert into", "VALUES", "values",
            "value", "IN", "in", "NOT IN", "not in", "ORDER BY", "order by", "ASC", "asc", "DESC", "desc", "GROUP BY",
            "group by", "LIMIT", "limit", "OFFSET", "offset", "NULL", "null", "IS", "is", "NOT", "not", "AND", "and",
            "OR", "or", "CALL", "call", "USE", "use", "USE INDEX", "ON DUPLICATE KEY UPDATE", "on duplicate key update",
            "SET", "set", "@@GLOBAL.read_only", "@@session.x", "administrator command:", "Init DB", "COUNT(*)",
            "count(*)", "IFNULL", "NOW()", "COALESCE", "LIKE", "like", "->", "->>", "-", "+", "*", "/", "%", "=", "<",
            ">", "<>", "!=", ">=", "<=", ",", ";", "(", ")", "[", "]", ".", ":", "#" };

    private static final String[] IDENTIFIERS = {
            "t", "users", "a_b", "_name", "T1", "table-1", "org235", "123foo", "foo_1", "foo_2_3", "rt_5min", "db",
            "schema.table", "prices.rt_5min", "external_catalog.database_name.table_name", "`Users`", "`ID`",
            "`table-1`", "`master-db-1`.`table-1`", "`a``b`", "`\\`", "中文表", "表1", "emoji🎉", "АБВ", "İstanbul",
            "K", "Ǆ", "ẞ", "ΑΒΓ", "ＡＢ", "𐐀", "𞤀", "𐲀", "x", "y", "scores", "data", "arr", "map" };

    private static final String[] NUMBERS = {
            "0", "1", "7", "007", "12", "1001", "12.5", ".5", "5.", "1e5", "1E-5", "1e+3", "-12.25", "+6e-30", "-6.00",
            "0x0", "0xdeadbeaf", "0b1010", "12ff", "12ffz", "1.2.3", "99999999999999999999999" };

    private static final String[] STRINGS = {
            "'a'", "''", "'It\\'s'", "'\\''", "\"dq\"", "\"it's\"", "'中文'", "'中文🍐'", "'\\\\'", "'a\\nb'", "'\\n'",
            "'(2)'", "'This is a trick: ). More values.'", "'-- not a comment'", "'/* not a comment */'",
            "'-> in string'", "'->> also'", "'unterminated", "\"unterminated", "'\\'", "'a\\\\'", "x'0F'", "x'123'",
            "b'10101'", "'=NULL'", "'VALUES (1)'", "'中文梨'", "N'a b'" };

    private static final String[] LISTS = {
            "IN (1,2,3)", "IN (4)", "IN(5)", "IN (SELECT id FROM t WHERE x=5)", "IN(SELECT id FROM t)",
            "IN ( select b from c )", "IN (x, y+1)", "IN ('1','2')", "IN ()", "in()", "VALUES (1,'a'),(2,'b')",
            "VALUES (9)", "VALUES(1)", "VALUES ()", "values ()", "VALUES (NOW())", "[1,2,3]", "[4,5,6]", "[[1,2],[3,4]]",
            "[-1,-2]", "[a[1], 2]", "map('a',1,'b',2)", "(1,2)", "(1+2)", "()" };

    private static final String[] ARROWS = {
            "x -> x + 1", "x -> x + 100", "data->'name'", "data ->> 'name'", "data ->> \"k\"", "a->b", "a-1", "a - 1",
            "a-->b", "a -> -1", "->", "-> x", "x->" };

    private static final String[] COMMENTS = {
            "/* foo */", "/*! SQL_NO_CACHE */", "/*!40001 SQL_NO_CACHE */", "/*+ SET_VAR(query_timeout=100) */",
            "/*+ MAX_EXECUTION_TIME(7995) */", "-- bar\n", "-- bar\r\n", "# comment\n", "### Channels ###\n",
            "/* /e */", "/*/this/is/also/a/comment*/", "/* -- S++ SU ABORTABLE -- */", "/* unterminated", "/*",
            "*/", "--", "-- x", "--\n", "#", "/**/", "/*\n * multi\n line */" };

    private static final String[] WHITESPACE = {
            " ", "  ", "   ", "\t", "\n", "\r\n", "\n\n", " \t ", "\f", "\u000B", "\u00A0", "\u3000", "\u2028",
            " \n\t " };

    private static final String[] EDGES = {
            "", " ", "  ", "\n", "a", "1", "-", "--", "-- ", "---", "->", "->>", "'", "\"", "`", "\\",
            "x'", "b'", "(", ")", "()", "in(", "in (", "in ()", "in()", "values ()", "values()", "call", "call ",
            "call foo(", "call foo(1,2)", "use", "use ", "use db01", "use `foo`", "use index(x)", "select use",
            "null", "is null", "is not null", "not null", "null, 1", "b = null", "order by a asc", "order by a asc, b",
            "order by a ASC, b DESC", "administrator command: Init DB", "administrator command:", "set @@global.x=1",
            "select null, 5.001, 5001. from foo", "select 0e0, +6e-30, -6.00 from foo", "select 0x0, x'123', 0b1010",
            "select sleep(2)", "select a in(1)", "select a in(1) and b in(2)", "select a in (1) and b in (2)",
            "insert into t values(1) values(2)", "\u0000", "select a\u0000b from t", "select a=\u0000",
            "select * from t where a='unfinished", "select 1; select 2;", "SELECT '' '' ''", "SELECT 'a' 'b' 'c' 'd'",
            "select `col` from `table-1` where `id` = 5", "select * from `master-db-1`", "select /*+ h */ 1",
            "select data -> 'name'", "SELECT data->'name' FROM users", "SELECT array_map(x -> x + 1, [1,2,3])",
            "select [1,2,3]", "select [1,2,3], map('a',1,'b',2)", "select array_filter(x -> x > 10, scores)" };

    private static final String[] UNIFORM_LENGTHS = {
            "a", "select ", "x", "1", " ", "-", "'", "é", "中", "🍐" };

    private final Random random;

    public RandomSqlGenerator(long seed) {
        this.random = new Random(seed);
    }

    /** Generates {@code count} pseudo-random SQL texts. */
    public List<String> generate(int count) {
        List<String> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            out.add(generateOne());
        }
        return out;
    }

    private String generateOne() {
        int kind = random.nextInt(100);
        if (kind < 60) {
            return generateStructured(random.nextInt(3) + 1);
        }
        if (kind < 75) {
            return generateChain();
        }
        if (kind < 85) {
            return pick(EDGES);
        }
        if (kind < 92) {
            return generateLengthBoundary();
        }
        return generateUnicodeHeavy();
    }

    /** Keyword/identifier/value soup of roughly {@code statements} statements. */
    private String generateStructured(int statements) {
        StringBuilder sb = new StringBuilder();
        for (int s = 0; s < statements; s++) {
            int tokens = 3 + random.nextInt(18);
            for (int i = 0; i < tokens; i++) {
                int r = random.nextInt(100);
                if (r < 30) {
                    sb.append(pick(KEYWORDS));
                } else if (r < 50) {
                    sb.append(pick(IDENTIFIERS));
                } else if (r < 65) {
                    sb.append(pick(NUMBERS));
                } else if (r < 78) {
                    sb.append(pick(STRINGS));
                } else if (r < 88) {
                    sb.append(pick(LISTS));
                } else if (r < 94) {
                    sb.append(pick(COMMENTS));
                } else {
                    sb.append(pick(ARROWS));
                }
                if (random.nextInt(10) < 7) {
                    sb.append(pick(WHITESPACE));
                }
            }
            if (random.nextBoolean()) {
                sb.append(';');
            }
            if (s + 1 < statements) {
                sb.append(random.nextBoolean() ? ' ' : '\n');
            }
        }
        return sb.toString();
    }

    /** Nesting of subqueries and parenthesised lists up to a random depth. */
    private String generateChain() {
        int depth = random.nextInt(5);
        String inner = pick(IDENTIFIERS) + " " + pick(new String[] { "=", ">", "<", "in", "like" }) + " "
                + pick(NUMBERS);
        for (int d = 0; d < depth; d++) {
            String head = pick(new String[] { "select * from a where a.id in (select b from c where d ",
                    "select * from t where (x ", "insert into t values (", "select array_map(x -> x + 1, " });
            inner = head + inner + pick(new String[] { ")", "))", ", 1)", ")" });
        }
        return inner;
    }

    /** Inputs whose length lands on or near boundaries of the scanner. */
    private String generateLengthBoundary() {
        int len = pick(new int[] { 0, 1, 2, 3, 5, 6, 7, 8, 9, 10, 15, 16, 17, 31, 32, 63, 64, 100, 255, 256, 1000,
                4096, 65535, 65536, 100000 });
        String unit = pick(UNIFORM_LENGTHS);
        StringBuilder sb = new StringBuilder();
        while (sb.length() < len) {
            sb.append(unit);
        }
        String s = sb.toString();
        // Cut at a code point boundary; a lone surrogate is not valid input.
        int end = Math.min(len, s.length());
        if (end > 0 && end < s.length() && Character.isHighSurrogate(s.charAt(end - 1))) {
            end--;
        }
        s = s.substring(0, end);
        switch (random.nextInt(4)) {
        case 1:
            return s + "select 1";
        case 2:
            return "select 1" + s;
        case 3:
            return s + "'" + s;
        default:
            return s;
        }
    }

    /** Identifiers and literals full of case-mapped and supplementary code points. */
    private String generateUnicodeHeavy() {
        StringBuilder sb = new StringBuilder("SELECT ");
        int n = 1 + random.nextInt(6);
        for (int i = 0; i < n; i++) {
            int cp;
            switch (random.nextInt(8)) {
            case 0:
                cp = 0x0100 + random.nextInt(0x1FF); // Latin Extended (İ, Ǆ, ...)
                break;
            case 1:
                cp = 0x0370 + random.nextInt(0x60); // Greek
                break;
            case 2:
                cp = 0x0400 + random.nextInt(0xFF); // Cyrillic
                break;
            case 3:
                cp = 0x1E900 + random.nextInt(0x60); // Adlam (4-byte, case-mapped)
                break;
            case 4:
                cp = 0x10400 + random.nextInt(0x60); // Deseret (4-byte, case-mapped)
                break;
            case 5:
                cp = 0xFF00 + random.nextInt(0x60); // full-width forms
                break;
            case 6:
                cp = 0x1F300 + random.nextInt(0x100); // emoji (surrogate pair)
                break;
            default:
                cp = 0x4E00 + random.nextInt(0x500); // CJK
                break;
            }
            sb.appendCodePoint(cp);
        }
        sb.append(", '");
        sb.append(pick(IDENTIFIERS));
        sb.append("' FROM ");
        sb.append(pick(IDENTIFIERS));
        if (random.nextBoolean()) {
            sb.append(" WHERE ").append(pick(IDENTIFIERS)).append(" = ").append(pick(NUMBERS));
        }
        return sb.toString();
    }

    private String pick(String[] values) {
        return values[random.nextInt(values.length)];
    }

    private int pick(int[] values) {
        return values[random.nextInt(values.length)];
    }
}
