package com.github.cg831344.sqlfingerprint.upstream;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.github.cg831344.sqlfingerprint.PerconaFingerprint;

/**
 * Port of upstream {@code TestFingerprintBasic} (query_test.go), all 36 table
 * cases. Case names are the Go sub-test names with spaces replaced by
 * underscores.
 */
class FingerprintBasicTest {

    static Arguments c(String name, String query, String expected) {
        return Arguments.of(name, query, expected);
    }

    static Stream<Arguments> cases() {
        return Stream.of(
                // Test cases for fingerprinting SQL queries
                c("Basic_SELECT", "SELECT c FROM t WHERE id=1", "select c from t where id=?"),
                c("UPDATE_with_value_similar_to_one-line_comment",
                        "UPDATE groups_search SET  charter = '   -------3\\'\\' XXXXXXXXX.\\n    \\n    -----------------------------------------------------', show_in_list = 'Y' WHERE group_id='aaaaaaaa'",
                        "update groups_search set charter = ?, show_in_list = ? where group_id=?"),
                // PT treats this as "mysqldump", but we don't do any special fingerprints.
                c("no_special_fingerprint", "SELECT /*!40001 SQL_NO_CACHE */ * FROM `film`",
                        "select /*!40001 sql_no_cache */ * from `film`"),
                c("stored_procedure_calls", "CALL foo(1, 2, 3)", "call foo"),
                c("fingerprint_admin_commands_as_themselves", "administrator command: Init DB",
                        "administrator command: Init DB"),
                c("remove_identifier_from_USE", "use `foo`", "use ?"),
                c("handle_bug_from_perlmonks_thread_728718", "select null, 5.001, 5001. from foo",
                        "select ?, ?, ? from foo"),
                c("quoted_strings", "select 'hello', '\nhello\n', \"hello\", '\\'' from foo", "select ?, ?, ?, ? from foo"),
                c("handles_trailing_newline", "select 'hello'\n", "select ?"),
                // interpreted as "select '\\' from foo"
                c("handle_backslashes_in_values", "select '\\\\' from foo", "select ? from foo"),
                c("collapse_whitespace", "select   foo", "select foo"),
                c("lowercases,_replaces_integer", "SELECT * from foo where a = 5", "select * from foo where a = ?"),
                c("handles_floating_point_numbers", "select 0e0, +6e-30, -6.00 from foo where a = 5.5 or b=0.5 or c=.5",
                        "select ?, ?, ? from foo where a = ? or b=? or c=?"),
                c("hex/bit", "select 0x0, x'123', 0b1010, b'10101' from foo", "select ?, ?, ?, ? from foo"),
                c("collapses_whitespaces", " select  * from\nfoo where a = 5", "select * from foo where a = ?"),
                c("IN_lists_with_spaces", "select * from foo where a in (5) and b in (5, 8,9 ,9 , 10)",
                        "select * from foo where a in(?+) and b in(?+)"),
                // Numeric table names.  By default, PT will return foo_n, etc. because
                // match_embedded_numbers is false by default for speed.
                c("numeric_table_names", "select foo_1 from foo_2_3", "select foo_1 from foo_2_3"),
                c("numeric_table_name_prefixes", "select 123foo from 123foo", "select 123foo from 123foo"),
                c("numeric_table_name_prefixes_with_underscores", "select 123_foo from 123_foo",
                        "select 123_foo from 123_foo"),
                c("string_that_needs_no_changes", "insert into abtemp.coxed select foo.bar from foo",
                        "insert into abtemp.coxed select foo.bar from foo"),
                c("limit_alone", "select * from foo limit 5", "select * from foo limit ?"),
                c("limit_with_comma-offset", "select * from foo limit 5, 10", "select * from foo limit ?, ?"),
                c("limit_with_offset", "select * from foo limit 5 offset 10", "select * from foo limit ? offset ?"),
                c("insert_with_quoted_keyword_as_column", "INSERT INTO test (ID, `Value`) VALUES (1 ,1)",
                        "insert into test (id, `value`) values(?+)"),
                c("insert_with_non-quoted_keyword_as_column", "INSERT INTO test (ID, Value) VALUES (1 ,1)",
                        "insert into test (id, value) values(?+)"),
                c("insert_with_non-quoted_keyword_and_space_as_column", "INSERT INTO test (ID, Value ) VALUES (1 ,1)",
                        "insert into test (id, value ) values(?+)"),
                c("insert_with_keyword_as_first_column_name", "INSERT INTO test ( In , ID) VALUES (1,1)",
                        "insert into test ( in , id) values(?+)"),
                c("insert_with_value_keyword_as_first_column_name", "INSERT INTO test ( In , ID) VALUES (1,1)",
                        "insert into test ( in , id) values(?+)"),
                c("insert_duplicate_with_keyword_as_column_name",
                        "INSERT INTO test (id, value) VALUES (1, 10) ON DUPLICATE KEY UPDATE value = VALUES(value) + 5",
                        "insert into test (id, value) values(?+) on duplicate key update value = values(value) + ?"),
                c("insert_duplicate_with_keyword_and_space_as_column_name",
                        "INSERT INTO test (id, value ) VALUES (1, 10) ON DUPLICATE KEY UPDATE value = VALUES(value ) + 5",
                        "insert into test (id, value ) values(?+) on duplicate key update value = values(value ) + ?"),
                c("fingerprint_load_data_infile", "LOAD DATA INFILE '/tmp/foo.txt' INTO db.tbl",
                        "load data infile ? into db.tbl"),
                c("fingerprint_db.tbl<number>name_(preserve_number()", "SELECT * FROM prices.rt_5min where id=1",
                        "select * from prices.rt_5min where id=?"),
                // bug 1174956
                c("fingerprint_/*_--_comment_*/_SELECT",
                        "/* -- S++ SU ABORTABLE -- spd_user: rspadim */SELECT SQL_SMALL_RESULT SQL_CACHE DISTINCT centro_atividade FROM est_dia WHERE unidade_id=1001 AND item_id=67 AND item_id_red=573",
                        "select sql_small_result sql_cache distinct centro_atividade from est_dia where unidade_id=? and item_id=? and item_id_red=?"),
                c("fingerprint_INSERT_INTO_t_(ts)_VALUES_(NOW())", "INSERT INTO t (ts) VALUES (NOW())",
                        "insert into t (ts) values(?+)"),
                c("fingerprint_INSERT_INTO_t_(ts)_VALUES_('()',_'\\(','\\)')",
                        "INSERT INTO t (ts) VALUES ('()', '\\(', '\\)')", "insert into t (ts) values(?+)"),
                c("select_with_backticks", "SELECT `col` FROM `table-1` WHERE `id` = 5",
                        "select `col` from `table-1` where `id` = ?"));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("cases")
    void fingerprint(String name, String query, String expected) {
        assertEquals(expected, PerconaFingerprint.fingerprint(query), name);
    }
}
