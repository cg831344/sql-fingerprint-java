package com.github.cg831344.sqlfingerprint.starrocks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.github.cg831344.sqlfingerprint.PerconaFingerprint;

/** Acceptance targets of STARROCKS_V1 (AGENT_PROMPT.md section 4). */
class StarRocksFingerprintTest {

    private static String fp(String sql) {
        return StarRocksFingerprint.analyze(sql).fingerprint().orElse(null);
    }

    @Test
    void arrowAndCompareMustDiffer() {
        String arrow = fp("SELECT data -> 'name' FROM users");
        String compare = fp("SELECT data > 'name' FROM users");
        assertEquals("select data -> ? from users", arrow);
        assertEquals("select data > ? from users", compare);
        assertNotEquals(arrow, compare);
        // Upstream merges them; the extension does not.
        assertEquals(PerconaFingerprint.fingerprint("SELECT data -> 'name' FROM users"),
                PerconaFingerprint.fingerprint("SELECT data > 'name' FROM users"));
    }

    @Test
    void compactArrowIsKept() {
        assertEquals("select data->? from users", fp("SELECT data->'name' FROM users"));
        assertEquals("select data->>? from users", fp("SELECT data->>'name' FROM users"));
        assertEquals("select data ->> ? from users", fp("SELECT data ->> 'name' FROM users"));
    }

    @Test
    void arrayLiteralsWithSameShapeAreMerged() {
        String a1 = fp("SELECT [1,2,3]");
        String a2 = fp("SELECT [4,5,6]");
        assertEquals("select [?,?,?]", a1);
        assertEquals("select [?,?,?]", a2);
        assertEquals(a1, a2);
        // Upstream keeps the first element and splits them.
        assertNotEquals(PerconaFingerprint.fingerprint("SELECT [1,2,3]"), PerconaFingerprint.fingerprint("SELECT [4,5,6]"));
    }

    @Test
    void lambdaKeepsArrowAndReplacesEveryNumber() {
        assertEquals("select array_map(x -> x + ?, [?,?,?])", fp("SELECT array_map(x -> x + 1, [1,2,3])"));
        assertEquals("select array_map(x -> x + ?, scores) from users", fp("SELECT array_map(x -> x + 100, scores) FROM users"));
        assertEquals("select array_map(x -> x + ?, scores) from users", fp("SELECT array_map(x -> x + 200, scores) FROM users"));
        assertEquals("select array_filter(x -> x > ?, scores) from users;", fp("SELECT array_filter(x -> x > 10, scores) FROM users;"));
    }

    @Test
    void arraysNegativeNestedIndexedAndExpressions() {
        assertEquals("select [?,?]", fp("select [-1,-2]"));
        assertEquals("select [?, ?]", fp("select [-1, -2]"));
        assertEquals("select [?,?,?]", fp("select [1,2,3]"));
        assertEquals("select [?,?,?]", fp("select [0.5,-1e3,0x1F]"));
        assertEquals("select [?, ?, ?]", fp("select [0.5, -1e3, 0x1F]"));
        assertEquals("select [[?,?],[?,?]]", fp("select [[1,2],[3,4]]"));
        assertEquals("select [?,a*b]", fp("select [1,a*b]"));
        assertEquals("select [?, a * b]", fp("select [1, a * b]"));
        assertEquals("select [?, a - b]", fp("select [1, a - b]"));
        assertEquals("select arr[?]", fp("select arr[1]"));
        assertEquals("select a[?]b[?]", fp("select a[1]b[2]"));
        assertEquals("select [a[?], b[?]]", fp("select [a[1], b[2]]"));
        assertEquals("select [a[?], b[?], ?]", fp("select [a[1], b[2], 3]"));

        // Operator handling is inherited from the core and not changed: a compact
        // binary +/- followed by an identifier loses its left operand upstream
        // ("select a-b from t" -> "select b from t"), and a number after + is
        // read as a signed number. The values below were confirmed with the Go
        // implementation (see docs/STARROCKS_V1.md).
        assertEquals("select b]", PerconaFingerprint.fingerprint("select [1,a-b]"));
        assertEquals("select [?b]", fp("select [1,a-b]"));
        assertEquals("select [1?,?]", PerconaFingerprint.fingerprint("select [1+2,3]"));
        assertEquals("select [??,?]", fp("select [1+2,3]"));
        assertEquals("select [a[?]?,?]", fp("select [a[1]+2,3]"));

        // Nested arrays inside a lambda.
        assertEquals("select array_map(x -> x + ?, [[?,?],[?,?]])",
                fp("SELECT array_map(x -> x + 1, [[1,2],[3,4]])"));
        assertEquals("select array_map(x -> x[?], arr)", fp("SELECT array_map(x -> x[1], arr)"));
        // A unary minus before an identifier is dropped upstream ("x > x"); inherited.
        assertEquals("select array_map(x > x, [1,?])", PerconaFingerprint.fingerprint("SELECT array_map(x -> -x, [1,2])"));
        assertEquals("select array_map(x -> x, [?,?])", fp("SELECT array_map(x -> -x, [1,2])"));
    }

    @Test
    void arrowEdgeCases() {
        assertEquals("select data -> ? -> ? from t", fp("SELECT data -> 'a' -> 'b' FROM t"));
        assertEquals("select array_map((x, y) -> x + y, a, b)", fp("SELECT array_map((x, y) -> x + y, a, b)"));
        assertEquals("select ?, c->d from t", fp("select 'a->b', c->d from t"));
        assertEquals("select ? , a->b", fp("select 1 /* -> */ , a->b"));
        assertEquals("select ? , a->b", fp("select 1 # -> \n, a->b"));
        assertEquals("select `a->b`, a->b", fp("select `a->b`, a->b"));
        // A dash directly after a digit is part of the number upstream, so the
        // arrow after a numeric literal is not recognised. Inherited behaviour.
        assertEquals("select ?>? from t", PerconaFingerprint.fingerprint("select 1->2 from t"));
        assertEquals("select ?>? from t", fp("select 1->2 from t"));
        assertEquals("select a1->?", fp("select a1->'x'"));
        // "-->" is handled exactly as upstream does.
        assertEquals("select >b", PerconaFingerprint.fingerprint("select a-->b"));
        assertEquals("select >b", fp("select a-->b"));
    }

    @Test
    void symbolsInsideStringsCommentsAndIdentifiersAreNotTouched() {
        assertEquals("select ? from t", fp("SELECT 'a -> b' FROM t"));
        assertEquals("select ? from t", fp("SELECT \"a->b\" FROM t"));
        assertEquals("select `a->b` from t", fp("SELECT `a->b` FROM t"));
        assertEquals("select `a-b` from t", fp("SELECT `a-b` FROM t"));
        assertEquals("select ?", fp("SELECT 1 -- a -> b\n"));
        assertEquals("select ?", fp("SELECT /* a -> b */ 1"));
        // Whitespace before a comma is kept, as upstream does.
        assertEquals("select ? , x -> y", fp("SELECT '->' , x -> y"));
        assertEquals("select ?->? from t", fp("SELECT 'a'->'b' FROM t"));
    }

    @Test
    void everythingElseFollowsTheCompatibleCore() {
        for (String[] c : new String[][] {
                { "SELECT * FROM users WHERE id=1", "select * from users where id=?" },
                { "SELECT * FROM users WHERE id = 2", "select * from users where id = ?" },
                { "SELECT * FROM users WHERE id=2;", "select * from users where id=?;" },
                { "SELECT * FROM users WHERE id IN (1,2,3)", "select * from users where id in(?+)" },
                { "SELECT * FROM users WHERE id IN (SELECT id FROM t WHERE x=5)", "select * from users where id in(select id from t where x=?)" },
                { "INSERT INTO t VALUES (1,2,3)", "insert into t values(?+)" },
                { "SELECT * FROM t ORDER BY a ASC", "select * from t order by a" },
                { "SELECT /*! SQL_NO_CACHE */ * FROM t", "select /*! sql_no_cache */ * from t" },
                { "SELECT c FROM org235.t", "select c from org235.t" },
                { "USE db01", "use ?" },
                { "CALL proc(1,2)", "call proc" },
                { "administrator command: Init DB", "administrator command: Init DB" } }) {
            assertEquals(c[1], fp(c[0]), c[0]);
            assertEquals(PerconaFingerprint.fingerprint(c[0]), fp(c[0]), "must equal Percona: " + c[0]);
        }
    }

    @Test
    void replaceNumbersInWordsIsAvailable() {
        assertEquals("select c from org?.t",
                StarRocksFingerprint.analyze("SELECT c FROM org235.t", true).fingerprint().orElse(null));
    }

    @Test
    void resultCarriesItsOwnAlgorithmIdentity() {
        StarRocksFingerprint.Result r = StarRocksFingerprint.analyze("SELECT data -> 'name' FROM users");
        assertEquals("STARROCKS_V1", r.algorithmId());
        assertEquals(StarRocksFingerprint.Status.OK, r.status());
        assertEquals(StarRocksFingerprint.Reason.NONE, r.reason());
        assertTrue(r.isReliable());
        assertEquals(Optional.of("STARROCKS_V1:" + r.queryId().get()), r.aggregationKey());
        assertEquals(PerconaFingerprint.id("select data -> ? from users"), r.queryId().get());
        // The ID is computed over the extension fingerprint, so it cannot collide
        // with the upstream ID of the same statement by construction.
        assertNotEquals(PerconaFingerprint.analyze("SELECT data -> 'name' FROM users").queryId(), r.queryId().get());
        assertFalse(r.toString().contains("select data"), "toString must not reveal the fingerprint text");
    }

    @Test
    void unreliableInputsAreFlaggedNotHidden() {
        assertEquals(StarRocksFingerprint.Reason.EMPTY_INPUT, StarRocksFingerprint.analyze("").reason());
        assertEquals(StarRocksFingerprint.Reason.UNTERMINATED_STRING,
                StarRocksFingerprint.analyze("SELECT * FROM t WHERE a='unfinished").reason());
        assertEquals(StarRocksFingerprint.Reason.UNTERMINATED_STRING,
                StarRocksFingerprint.analyze("select \"abc").reason());
        assertEquals(StarRocksFingerprint.Reason.UNTERMINATED_IDENTIFIER,
                StarRocksFingerprint.analyze("select `abc from t").reason());
        assertEquals(StarRocksFingerprint.Reason.UNTERMINATED_COMMENT,
                StarRocksFingerprint.analyze("select /* abc").reason());
        assertEquals(StarRocksFingerprint.Reason.UNTERMINATED_COMMENT,
                StarRocksFingerprint.analyze("select 1 /*").reason());
        assertEquals(StarRocksFingerprint.Reason.INPUT_TOO_LONG,
                StarRocksFingerprint.analyze("select 1", false, 5).reason());
        assertEquals(StarRocksFingerprint.Reason.UPSTREAM_PANIC,
                StarRocksFingerprint.analyze("select a in(1)").reason());

        StarRocksFingerprint.Result truncated = StarRocksFingerprint.analyze("SELECT * FROM t WHERE a='unfinished");
        assertEquals(StarRocksFingerprint.Status.UNRELIABLE, truncated.status());
        assertEquals(Optional.empty(), truncated.aggregationKey());
        // The text is still reported (it equals the upstream fingerprint) for diagnostics.
        assertEquals("select * from t where a=", truncated.fingerprint().get());
        assertEquals(Optional.empty(), StarRocksFingerprint.analyze("select 1", false, 5).fingerprint());

        // Not every truncation is detectable: a statement cut after a complete
        // token still looks fine to the scanner.
        assertEquals(StarRocksFingerprint.Status.OK, StarRocksFingerprint.analyze("SELECT * FROM t WHERE a=1 AND b").status());
        assertEquals(StarRocksFingerprint.Status.OK, StarRocksFingerprint.analyze("select 1", false, 8).status());
        assertEquals(StarRocksFingerprint.Status.OK, StarRocksFingerprint.analyze("select 12345", false, 0).status());
    }
}
