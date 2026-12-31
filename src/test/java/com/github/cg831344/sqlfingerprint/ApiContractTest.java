package com.github.cg831344.sqlfingerprint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Contracts of the public API that are not covered by the upstream port. */
class ApiContractTest {

    @Test
    void nullIsRejected() {
        assertThrows(NullPointerException.class, () -> PerconaFingerprint.fingerprint(null));
        assertThrows(NullPointerException.class, () -> PerconaFingerprint.fingerprint(null, true));
        assertThrows(NullPointerException.class, () -> PerconaFingerprint.id(null));
        assertThrows(NullPointerException.class, () -> PerconaFingerprint.analyze(null));
        assertThrows(NullPointerException.class, () -> PerconaFingerprint.analyze(null, true));
        assertThrows(NullPointerException.class,
                () -> com.github.cg831344.sqlfingerprint.starrocks.StarRocksFingerprint.analyze(null));
    }

    @Test
    void unpairedSurrogatesAreRejectedInsteadOfReplaced() {
        // A lone surrogate has no UTF-8 form; silently encoding it as '?' would
        // fabricate a result that Go could never produce.
        assertThrows(IllegalArgumentException.class, () -> PerconaFingerprint.fingerprint("\uD800"));
        assertThrows(IllegalArgumentException.class, () -> PerconaFingerprint.fingerprint("select a\udc00b from t"));
        assertThrows(IllegalArgumentException.class, () -> PerconaFingerprint.fingerprint("select 1 \uD83C"));
        assertThrows(IllegalArgumentException.class, () -> PerconaFingerprint.id("\uD800"));
        assertThrows(IllegalArgumentException.class, () -> PerconaFingerprint.analyze("\uDBFF"));
        // A valid surrogate pair is fine.
        assertEquals("select ? as \uD83C\uDF50", PerconaFingerprint.fingerprint("SELECT 1 AS \uD83C\uDF50"));
    }

    @Test
    void errorMessagesDoNotLeakSql() {
        String sql = "secret_table secret_value";
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> PerconaFingerprint.fingerprint(sql + "\uD800"));
        assertFalse(e.getMessage().contains("secret"));
        UpstreamPanicException p = assertThrows(UpstreamPanicException.class,
                () -> PerconaFingerprint.fingerprint("select a in(1)"));
        assertFalse(p.getMessage().contains("select"));
        assertTrue(p.getMessage().contains("length"));
    }

    @Test
    void upstreamPanicIsMirrored() {
        // A compact value list makes the upstream output one byte longer than its
        // buffer; Go panics, the port reports the same condition.
        assertThrows(UpstreamPanicException.class, () -> PerconaFingerprint.fingerprint("select a in(1)"));
        assertThrows(UpstreamPanicException.class, () -> PerconaFingerprint.fingerprint("select a in(1) and b in(2)"));
        assertThrows(UpstreamPanicException.class,
                () -> PerconaFingerprint.fingerprint("insert into t values(1) on duplicate key update a=1"));
        // With a space the output fits, as in Go.
        assertEquals("select a in(?+) and b in(?+)", PerconaFingerprint.fingerprint("select a in (1) and b in (2)"));
    }

    @Test
    void analyzeReturnsImmutableConsistentResult() {
        Analysis a = PerconaFingerprint.analyze("SELECT * FROM users WHERE id=1");
        Analysis b = PerconaFingerprint.analyze("SELECT * FROM users WHERE id=2");
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertEquals("select * from users where id=?", a.fingerprint());
        assertEquals("CFBB5352F61B370B", a.queryId());
        assertEquals(PerconaFingerprint.id(a.fingerprint()), a.queryId());
        assertNotEquals(a, PerconaFingerprint.analyze("SELECT * FROM users WHERE id = 2"));
        assertFalse(a.toString().contains("select"), "toString must not reveal the fingerprint text");
        assertTrue(a.toString().contains("CFBB5352F61B370B"));
    }

    @Test
    void idKeepsLeadingZerosAndUsesLastEightBytes() {
        // MD5("hello world") = 5eb63bbbe01eeed093cb22bb8f5acdc3
        assertEquals("93CB22BB8F5ACDC3", PerconaFingerprint.id("hello world"));
        assertEquals("E9800998ECF8427E", PerconaFingerprint.id(""));
        assertEquals(16, PerconaFingerprint.id("x").length());
        assertTrue(PerconaFingerprint.id("x").matches("[0-9A-F]{16}"));
    }

    @Test
    void switchIsPerCallAndDoesNotLeak() {
        assertEquals("select c from org235.t", PerconaFingerprint.fingerprint("SELECT c FROM org235.t"));
        assertEquals("select c from org?.t", PerconaFingerprint.fingerprint("SELECT c FROM org235.t", true));
        assertEquals("select c from org235.t", PerconaFingerprint.fingerprint("SELECT c FROM org235.t"));
        assertEquals("select c from org235.t", PerconaFingerprint.fingerprint("SELECT c FROM org235.t", false));
    }

    @Test
    void constantsDescribeThePinnedUpstream() {
        assertEquals("v0.0.0-20260721111653-2a02c0e64767", PerconaFingerprint.UPSTREAM_VERSION);
        assertEquals("2a02c0e647674249997e5bb34fd115db5ebde7df", PerconaFingerprint.UPSTREAM_COMMIT);
        assertEquals("github.com/percona/go-mysql", PerconaFingerprint.UPSTREAM_MODULE);
        assertEquals("PERCONA_GO_MYSQL_QUERY_2A02C0E6", PerconaFingerprint.ALGORITHM_ID);
    }

    @Test
    void emptyStringKeepsUpstreamBehaviour() {
        assertEquals("", PerconaFingerprint.fingerprint(""));
        assertEquals("", PerconaFingerprint.fingerprint("   "));
        assertEquals("", PerconaFingerprint.fingerprint("\n\t"));
        assertEquals("E9800998ECF8427E", PerconaFingerprint.analyze("").queryId());
    }
}
