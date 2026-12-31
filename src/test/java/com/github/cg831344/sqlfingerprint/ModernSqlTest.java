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

class ModernSqlTest {
    // Each row has a query, a variant in the same group and one in a different group.
    static String[][] groups() {
        return new String[][] {
            {"WITH a AS (SELECT id FROM t WHERE n>1), b AS (SELECT id FROM a) SELECT * FROM b",
             "with a as (select id from t where n>9), b as (select id from a) select * from b",
             "WITH a AS (SELECT id FROM u WHERE n>1), b AS (SELECT id FROM a) SELECT * FROM b"},
            {"WITH RECURSIVE c(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM c WHERE n<5) SELECT * FROM c",
             "WITH RECURSIVE c(n) AS (SELECT 2 UNION ALL SELECT n+2 FROM c WHERE n<8) SELECT * FROM c",
             "WITH RECURSIVE c(n) AS (SELECT 1 UNION ALL SELECT n*2 FROM c WHERE n<5) SELECT * FROM c"},
            {"WITH a AS (WITH b AS (SELECT 1 AS k) SELECT k FROM b) SELECT * FROM a",
             "WITH a AS (WITH b AS (SELECT 8 AS k) SELECT k FROM b) SELECT * FROM a",
             "WITH a AS (WITH b AS (SELECT 1 AS k) SELECT * FROM b) SELECT * FROM a"},
            {"SELECT * FROM t WHERE id IN (WITH c AS (SELECT uid FROM orders) SELECT uid FROM c)",
             "SELECT * FROM t WHERE id IN /*note*/ (/* ) */ WiTh c AS (SELECT uid FROM orders) SELECT uid FROM c)",
             "SELECT * FROM t WHERE id IN (1,2)"},
            {"SELECT id FROM t WHERE id NOT IN (WITH c AS (SELECT k FROM a WHERE x IN(1)) SELECT k FROM c)",
             "SELECT id FROM t WHERE id NOT IN( -- note\nWITH c AS (SELECT k FROM a WHERE x IN(2,3)) SELECT k FROM c)",
             "SELECT id FROM t WHERE id NOT IN (WITH c AS (SELECT k FROM b WHERE x IN(1)) SELECT k FROM c)"},
            {"SELECT * FROM t QUALIFY ROW_NUMBER() OVER (PARTITION BY k ORDER BY ts ASC)=1",
             "SELECT * FROM t QUALIFY ROW_NUMBER() OVER (PARTITION BY k ORDER BY ts)=2",
             "SELECT * FROM t QUALIFY ROW_NUMBER() OVER (PARTITION BY k ORDER BY ts DESC)=1"},
            {"SELECT SUM(v) OVER(ORDER BY a ASC,b ASC ROWS BETWEEN 2 PRECEDING AND CURRENT ROW) FROM t",
             "SELECT SUM(v) OVER(ORDER BY a,b ROWS BETWEEN 7 PRECEDING AND CURRENT ROW) FROM t",
             "SELECT SUM(v) OVER(ORDER BY a,b RANGE BETWEEN 2 PRECEDING AND CURRENT ROW) FROM t"},
            {"SELECT COUNT(*) FROM t WHERE k>1 GROUP BY GROUPING SETS ((a,b),(a),())",
             "SELECT COUNT(*) FROM t WHERE k>2 GROUP BY GROUPING SETS ((a,b),(a),())",
             "SELECT COUNT(*) FROM t WHERE k>1 GROUP BY GROUPING SETS ((a,b),(b),())"},
            {"SELECT SUM(v) FROM t GROUP BY CUBE(a,b) HAVING SUM(v)>1",
             "SELECT SUM(v) FROM t GROUP BY CUBE(a,b) HAVING SUM(v)>8",
             "SELECT SUM(v) FROM t GROUP BY ROLLUP(a,b) HAVING SUM(v)>1"},
            {"SELECT COUNT(*) FROM t WHERE k='a' GROUP BY ROLLUP(a,b)",
             "SELECT COUNT(*) FROM t WHERE k='b' GROUP BY ROLLUP(a,b)",
             "SELECT COUNT(*) FROM t WHERE k='a' GROUP BY ROLLUP(b,a)"},
            {"SELECT doc->'a'->>'b' FROM t WHERE k=1", "SELECT doc->'x'->>'y' FROM t WHERE k=2",
             "SELECT doc->'a'->'b' FROM t WHERE k=1"},
            {"SELECT ARRAY<INT>[1, -2, NULL]", "SELECT ARRAY<INT>[9, 8, 7]", "SELECT ARRAY<INT>[1, -2]"},
            {"SELECT ARRAY[true, FALSE], MAP{1:true}, named_struct('flag', false)",
             "SELECT ARRAY[FALSE, true], MAP{2:FALSE}, named_struct('flag', TRUE)",
             "SELECT ARRAY[true, flag], MAP{1:true}, named_struct('flag', false)"},
            {"SELECT MAP{1:-2,3:4}", "SELECT MAP{-5:6,7:8}", "SELECT MAP{1:2}"},
            {"SELECT map('a', NULL)", "SELECT map('b', 8)", "SELECT map('a', col)"},
            {"SELECT named_struct('k', 1, 's', NULL)", "SELECT named_struct('k', 2, 's', 'x')",
             "SELECT named_struct('k', 1, 's', other)"},
            {"SELECT struct(1, 'x', NULL)", "SELECT struct(8, 'y', 1)", "SELECT struct(1, 'x', id)"},
            {"SELECT array_map((x,y)->x+y+1,[1,2],[3,4])", "SELECT array_map((x,y)->x+y+3,[5,6],[7,8])",
             "SELECT array_map((x,y)->x-y+1,[1,2],[3,4])"},
            {"SELECT array_filter(x -> x IN(1), arr)", "SELECT array_filter(x -> x IN/**/(2,3), arr)",
             "SELECT array_filter(x -> x NOT IN(1), arr)"},
            {"SELECT * FROM t CROSS JOIN UNNEST([1,2]) AS u(n)", "SELECT * FROM t CROSS JOIN UNNEST([3,4]) AS u(n)",
             "SELECT * FROM t CROSS JOIN UNNEST(t.arr) AS u(n)"},
            {"SELECT * FROM t LEFT JOIN LATERAL (SELECT v FROM a WHERE k=t.k LIMIT 1) u ON TRUE",
             "SELECT * FROM t LEFT JOIN LATERAL (SELECT v FROM a WHERE k=t.k LIMIT 2) u ON TRUE",
             "SELECT * FROM t LEFT JOIN LATERAL (SELECT v FROM a WHERE k=t.id LIMIT 1) u ON TRUE"},
            {"INSERT INTO dst WITH c AS (SELECT * FROM t WHERE x=1) SELECT * FROM c",
             "INSERT INTO dst WITH c AS (SELECT * FROM t WHERE x=2) SELECT * FROM c",
             "INSERT INTO dst WITH c AS (SELECT * FROM u WHERE x=1) SELECT * FROM c"}
        };
    }

    @ParameterizedTest
    @MethodSource("groups")
    void groupsByTemplate(String sql, String same, String different) {
        Analysis a = analyze(sql);
        Analysis b = analyze(same);
        Analysis c = analyze(different);
        assertEquals(a.fingerprint(), b.fingerprint());
        assertEquals(a.queryId(), b.queryId());
        assertNotEquals(a.fingerprint(), c.fingerprint());
        assertNotEquals(a.queryId(), c.queryId());
    }

    static String[][] fingerprints() {
        return new String[][] {
            {"SELECT id IN (WITH c AS (SELECT k FROM t WHERE x=2) SELECT k FROM c)",
             "select id in(with c as (select k from t where x=?) select k from c)"},
            {"SELECT id IN ((/* ) */SELECT k FROM t) UNION ALL (SELECT k FROM u))",
             "select id in((select k from t) union all (select k from u))"},
            {"SELECT id IN (SELECT k FROM a WHERE k IN ((WITH c AS (SELECT 1) SELECT * FROM c)))",
             "select id in(select k from a where k in((with c as (select ?) select * from c)))"},
            {"SELECT id IN (1,(SELECT k FROM t))", "select id in(?,(select k from t))"},
            {"INSERT INTO t VALUES (1),((WITH c AS (SELECT 2) SELECT * FROM c))",
             "insert into t values(?),((with c as (select ?) select * from c))"},
            {"SELECT id IN (within, with_id, 'WITH c', (selective), `with`, /* WITH */ 1)", "select id in(?+)"},
            {"SELECT id IN (with_suffix,2)", "select id in(?+)"},
            {"SELECT id IN (WITHIN,2)", "select id in(?+)"},
            {"SELECT id IN ('WITH c AS (SELECT 1)', `WITH`, /* SELECT */ 1)", "select id in(?+)"},
            {"SELECT id IN (WITH RECURSIVE c(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM c WHERE n<5) SELECT n FROM c)",
             "select id in(with recursive c(n) as (select ? union all select n+? from c where n<?) select n from c)"},
            {"SELECT id IN/**/(1,2)", "select id in(?+)"},
            {"INSERT INTO t VALUES (1) /* first */, /* second */ (2)", "insert into t values(?+)"},
            {"SELECT MAP<INT,DOUBLE>{-1:.2,3:-4e5}, MAP{'k':NULL}, arr[2:5]",
             "select map<int,double>{?:?,?:?}, map{?:?}, arr[?:?]"},
            {"SELECT MAP{1:[2,3],4:[5,6]}, arr[:3], :1, :2", "select map{?:[?,?],?:[?,?]}, arr[:?], :1, :2"},
            {"SELECT array_filter(x -> x IS NOT NULL, [1, NULL]), IF(a IS NULL, 1, NULL)",
             "select array_filter(x -> x is not null, [?, ?]), if(a is null, ?, ?)"},
            {"SELECT array_filter(x -> x IS TRUE, [TRUE, FALSE]), IF(a IS FALSE, TRUE, false)",
             "select array_filter(x -> x is true, [?, ?]), if(a is false, ?, ?)"},
            {"SELECT * FROM t CROSS JOIN LATERAL UNNEST([MAP{1:[2,3]}]) AS u(m)",
             "select * from t cross join lateral unnest([map{?:[?,?]}]) as u(m)"},
            {"SELECT rank() OVER(ORDER BY a ASC,b ASC), dense_rank() OVER (ORDER BY x DESC) FROM t",
             "select rank() over(order by a,b), dense_rank() over (order by x desc) from t"},
            {"SELECT SUM(v) OVER w FROM t WINDOW w AS (ORDER BY ts ASC)",
             "select sum(v) over w from t window w as (order by ts)"},
            {"SELECT * FROM t ORDER BY SUM(v) OVER (ORDER BY ts ASC) ASC",
             "select * from t order by sum(v) over (order by ts)"},
            {"SELECT rank() OVER (ORDER BY `asc` ASC NULLS LAST), ascii_col FROM t",
             "select rank() over (order by `asc` nulls last), ascii_col from t"}
        };
    }

    @ParameterizedTest
    @MethodSource("fingerprints")
    void checksExactText(String sql, String expected) {
        assertEquals(expected, analyze(sql).fingerprint());
    }

    private static Analysis analyze(String sql) {
        Analysis a = PerconaFingerprint.analyze(sql);
        Result r = StarRocksFingerprint.analyze(sql);
        assertTrue(r.isReliable(), sql);
        assertEquals(a.fingerprint(), r.fingerprint().get());
        assertEquals(a.queryId(), r.queryId().get());
        assertEquals(r.algorithmId() + ":" + a.queryId(), r.aggregationKey().get());
        return a;
    }

    @Test
    void cteSubqueryInheritsOptionsAndDepthLimit() {
        String sql = "SELECT id IN (WITH c1 AS (SELECT k FROM t23) SELECT k FROM c1)";
        assertEquals("select id in(with c? as (select k from t?) select k from c?)",
                PerconaFingerprint.fingerprint(sql, true));
        assertEquals("select org?null, c? from t?", PerconaFingerprint.fingerprint("SELECT org23null, c1 FROM t23", true));
        String nested = "SELECT 1";
        for (int i = 0; i < 128; i++) {
            nested = "WITH c AS (SELECT 1) SELECT x IN (" + nested + ") FROM c";
        }
        analyze(nested);
        String excessive = "SELECT x IN (" + nested + ")";
        assertThrows(UpstreamPanicException.class, () -> PerconaFingerprint.fingerprint(excessive));
        assertUnreliable(excessive, Reason.UPSTREAM_PANIC);
    }

    @Test
    void incompleteCteListsHaveNoKey() {
        assertUnreliable("SELECT id IN /* note */ (WITH c AS (SELECT 1) SELECT * FROM c", Reason.UNTERMINATED_LIST);
        assertUnreliable("SELECT id IN (WITH c AS (SELECT 'oops)", Reason.UNTERMINATED_STRING);
        assertUnreliable("SELECT id IN (WITH c AS (SELECT 1 /*oops)", Reason.UNTERMINATED_COMMENT);
    }

    private static void assertUnreliable(String sql, Reason reason) {
        Result r = StarRocksFingerprint.analyze(sql);
        assertEquals(reason, r.reason());
        assertFalse(r.aggregationKey().isPresent());
    }
}
