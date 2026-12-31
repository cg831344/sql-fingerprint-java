package com.github.cg831344.sqlfingerprint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.github.cg831344.sqlfingerprint.starrocks.StarRocksFingerprint;
import com.github.cg831344.sqlfingerprint.starrocks.StarRocksFingerprint.Reason;
import com.github.cg831344.sqlfingerprint.starrocks.StarRocksFingerprint.Result;

class ScannerRegressionTest {
    static String[][] queries() {
        return new String[][] {
            {"select a in(1)", "select a in(?+)"},
            {"select a in(1) and b in(2)", "select a in(?+) and b in(?+)"},
            {"select a in (1), b in (2)", "select a in(?+), b in(?+)"},
            {"insert into t values(1),(2) on duplicate key update a=3",
                    "insert into t values(?+) on duplicate key update a=?"},
            {"select a in (select b from t where id in(1))", "select a in(select b from t where id in(?+))"},
            {"select a in (selective, b)", "select a in(?+)"},
            {"select a in (1, /*)*/ 2)", "select a in(?+)"},
            {"select a in (1, `)`)", "select a in(?+)"},
            {"select a in (select b from t where id=1 /*)*/)", "select a in(select b from t where id=?)"},
            {"select a in (select b from t -- )\n where id=1)", "select a in(select b from t where id=?)"},
            {"select x in (/* c */ SELECT a FROM t)", "select x in(select a from t)"},
            {"select /*! SQL_NO_CACHE */ a from t where id=1", "select /*! sql_no_cache */ a from t where id=?"},
            {"select a=NULL, ifnull(b,Null), c is null, d is not null", "select a=?, ifnull(b,?), c is null, d is not null"},
            {"select a=-0x1E-2, b=1E+2", "select a=?-?, b=?"},
            {"select /*+ hint */ -1, a /* foo */ -2", "select ?, a -?"},
            {"select a from t where id like -1", "select a from t where id like ?"},
            {"select value  from t", "select value from t"},
            {"select a-b,a+b,b", "select a-b,a+b,b"},
            {"select 1-2,1+2,a+3,b-1,a/b,a*2,a%2", "select ?-?,?+?,a+?,b-?,a/b,a*?,a%?"},
            {"select 1e+3,0x4E-5,5e-2,1->2", "select ?,?-?,?,?->?"},
            {"select -x, -3,a=-12, a=-.5, a -1, a+ 3", "select -x, ?,a=?, a=?, a -?, a+ ?"},
            {"select .5, -.4, .123e+4", "select ?, ?, ?"},
            {"select a=(1+2)", "select a=(?+?)"},
            {"select [1,2], data->'name', a+b, b, a-b", "select [?,?], data->?, a+b, b, a-b"},
            {"select Ⱥ, İ, ẞ", "select ⱥ, i, ß"},
            {"select 'a''b', \"c\"\"d\"", "select ?, ?"},
            {"select a=X'B1',b=b'01'", "select a=?,b=?"},
            {"select a/*x*/+b", "select a+b"},
            {"select a/*x*/ from t", "select a from t"},
            {"select a#foo", "select a"},
            {"select 1 /* foo */+2", "select ? +?"},
            {"select a=1; select a = 2;", "select a=?; select a = ?;"},
            {"select `a+b`, '-3', 2.5e-7, x1 from t", "select `a+b`, ?, ?, x1 from t"}
        };
    }

    @ParameterizedTest
    @MethodSource("queries")
    void correctFingerprint(String sql, String expected) {
        Analysis a = PerconaFingerprint.analyze(sql);
        assertEquals(expected, a.fingerprint());
        Result r = StarRocksFingerprint.analyze(sql);
        assertTrue(r.isReliable());
        assertEquals(expected, r.fingerprint().get());
        assertEquals(a.queryId(), r.queryId().get());
    }

    @Test
    void groupingPreservesStructureAndFormatting() {
        assertNotEquals(PerconaFingerprint.analyze("select a-b"), PerconaFingerprint.analyze("select a+b"));
        assertNotEquals(PerconaFingerprint.analyze("select a+b"), PerconaFingerprint.analyze("select b"));
        assertEquals(PerconaFingerprint.analyze("select a in(1)"), PerconaFingerprint.analyze("select a in(2,3)"));
        assertNotEquals(PerconaFingerprint.analyze("select a=1"), PerconaFingerprint.analyze("select a = 1"));
        assertNotEquals(PerconaFingerprint.analyze("select a=1"), PerconaFingerprint.analyze("select a=1;"));
    }

    @Test
    void unreliableInputsHaveNoKey() {
        for (String sql : new String[]{" ", "\t\r\n", "/* foo */", "# foo", "-- foo"}) {
            assertUnreliable(sql, Reason.EMPTY_INPUT);
        }
        for (String sql : new String[]{"select a in (1,2", "insert into t values(1), (2", "select a in (select 1"}) {
            assertUnreliable(sql, Reason.UNTERMINATED_LIST);
        }
        assertUnreliable("select a in ('x", Reason.UNTERMINATED_STRING);
        assertUnreliable("select /*! abc", Reason.UNTERMINATED_COMMENT);
        assertUnreliable("select a in (1 /* )", Reason.UNTERMINATED_COMMENT);
        assertUnreliable("select a in (`a)", Reason.UNTERMINATED_IDENTIFIER);
        assertTrue(StarRocksFingerprint.analyze("select value  ").isReliable());
    }

    @Test
    void excessiveNestingDoesNotOverflowTheStack() {
        String sql = "select b";
        for (int i = 0; i < 129; ++i) {
            sql = "select a in (" + sql + ")";
        }
        final String nested = sql;
        UpstreamPanicException failure = assertThrows(UpstreamPanicException.class,
                () -> PerconaFingerprint.fingerprint(nested));
        assertFalse(failure.getMessage().contains("select"));
        assertUnreliable(sql, Reason.UPSTREAM_PANIC);
    }

    private static void assertUnreliable(String sql, Reason reason) {
        Result r = StarRocksFingerprint.analyze(sql);
        assertEquals(reason, r.reason(), sql);
        assertFalse(r.aggregationKey().isPresent(), sql);
    }
}
