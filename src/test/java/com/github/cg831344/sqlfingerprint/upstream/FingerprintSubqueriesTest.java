package com.github.cg831344.sqlfingerprint.upstream;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.github.cg831344.sqlfingerprint.PerconaFingerprint;

/**
 * Port of upstream {@code TestFingerprintSubqueries} (8 sub-tests) and
 * {@code TestFingerprintSystemVariableQueries} (1 sub-test). Both were added
 * in the pinned revision.
 */
class FingerprintSubqueriesTest {

    static Stream<Arguments> subqueries() {
        // Test cases for subqueries in IN clauses
        return Stream.of(
                Arguments.of("Simple_subquery", "select * from a where a.id in (select b from c)",
                        "select * from a where a.id in(select b from c)"),
                Arguments.of("multi_subquery",
                        "select a, b from t1,t2 where t1.c in (select a from t where b in (select b from c where d like 'foo%') and e > (select 3 * sum(a) from h where b = c and e = d and d >= '1994-01-01' and f < date_add ('1994-01-01',interval '1' year) and a = b and c = 'abc' order by e LIMIT 0,200))",
                        "select a, b from t1,t2 where t1.c in(select a from t where b in(select b from c where d like ?) and e > (select ? * sum(a) from h where b = c and e = d and d >= ? and f < date_add (?,interval ? year) and a = b and c = ? order by e limit ?,?))"),
                Arguments.of("Subquery_with_different_table", "select * from a where a.id in (select d from e)",
                        "select * from a where a.id in(select d from e)"),
                Arguments.of("Subquery_with_different_column", "select * from a where a.id in (select f from c)",
                        "select * from a where a.id in(select f from c)"),
                Arguments.of("Subquery_with_WHERE_clause", "select * from a where a.id in (select b from c where c.status = 'active')",
                        "select * from a where a.id in(select b from c where c.status = ?)"),
                Arguments.of("Value_list_should_still_use_(?+)", "select * from a where a.id in (1, 2, 3)",
                        "select * from a where a.id in(?+)"),
                Arguments.of("Mixed_case_SELECT", "select * from a where a.id in (SELECT b FROM c)",
                        "select * from a where a.id in(select b from c)"),
                Arguments.of("Subquery_with_spaces", "select * from a where a.id in ( select b from c )",
                        "select * from a where a.id in(select b from c)"));
    }

    static Stream<Arguments> systemVariableQueries() {
        // Test cases for system variable queries
        return Stream.of(Arguments.of("global_read_only", "set long_query_time = 0; SELECT @@GLOBAL.read_only AS Value",
                "set long_query_time = ?; select @@global.read_only as value"));
    }

    @ParameterizedTest(name = "TestFingerprintSubqueries/{0}")
    @MethodSource("subqueries")
    void subqueries(String name, String query, String expected) {
        assertEquals(expected, PerconaFingerprint.fingerprint(query), "Query: " + query);
    }

    @ParameterizedTest(name = "TestFingerprintSystemVariableQueries/{0}")
    @MethodSource("systemVariableQueries")
    void systemVariableQueries(String name, String query, String expected) {
        assertEquals(expected, PerconaFingerprint.fingerprint(query), "Query: " + query);
    }
}
