package com.github.cg831344.sqlfingerprint.upstream;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.github.cg831344.sqlfingerprint.PerconaFingerprint;

/**
 * Port of the assertion-style upstream tests in query_test.go. Each method
 * is one upstream assertion; the Go test function is named in the Javadoc.
 */
class UpstreamAssertionTests {

    /** {@code TestFingerprintValueList} */
    @Test
    void valueList_valuesList() {
        assertEquals("insert into foo(a, b, c) values(?+)",
                PerconaFingerprint.fingerprint("insert into foo(a, b, c) values(2, 4, 5)"));
    }

    /** {@code TestFingerprintValueList}: VALUES lists with multiple () */
    @Test
    void valueList_valuesListMultipleRows() {
        assertEquals("insert into foo(a, b, c) values(?+)",
                PerconaFingerprint.fingerprint("insert into foo(a, b, c) values(2, 4, 5) , (2,4,5)"));
    }

    /** {@code TestFingerprintValueList}: VALUES lists with VALUE() */
    @Test
    void valueList_valueFunction() {
        assertEquals("insert into foo(a, b, c) value(?+)",
                PerconaFingerprint.fingerprint("insert into foo(a, b, c) value(2, 4, 5)"));
    }

    /** {@code TestFingerprintValueList}: quoted values containing parentheses */
    @Test
    void valueList_quotedValues() {
        assertEquals("insert into foo values(?+)", PerconaFingerprint.fingerprint(
                "insert into foo values (1, '(2)', 'This is a trick: ). More values.', 4)"));
    }

    /** {@code TestFingerprintInList} */
    @Test
    void inList_strings() {
        assertEquals("select * from t where (base.nid in(?+))",
                PerconaFingerprint.fingerprint("select * from t where (base.nid IN  ('1412', '1410', '1411'))"));
    }

    /** {@code TestFingerprintInList} */
    @Test
    void inList_stringsAndOtherConditions() {
        assertEquals("select id, name, parent, type from posts where _name in(?+) and (type = ? or type = ?)",
                PerconaFingerprint.fingerprint(
                        "SELECT ID, name, parent, type FROM posts WHERE _name IN ('perf','caching') AND (type = 'page' OR type = 'attachment')"));
    }

    /** {@code TestFingerprintInList} */
    @Test
    void inList_multipleListsAndOrderBy() {
        assertEquals("select t from field where (entity_type = ?) and (entity_id in(?+)) and (language in(?+)) and (deleted = ?) order by delta",
                PerconaFingerprint.fingerprint(
                        "SELECT t FROM field WHERE  (entity_type = 'node') AND (entity_id IN  ('609')) AND (language IN  ('und')) AND (deleted = '0') ORDER BY delta ASC"));
    }

    /** {@code TestFingerprintOrderBy}: Remove ASC from ORDER BY (Issue 1030) */
    @Test
    void orderBy_removesAsc() {
        assertEquals("select c from t where i=? order by c",
                PerconaFingerprint.fingerprint("select c from t where i=1 order by c asc"));
    }

    /** {@code TestFingerprintOrderBy}: Remove only ASC from ORDER BY */
    @Test
    void orderBy_removesOnlyAsc() {
        assertEquals("select * from t where i=? order by a, b, d desc, e",
                PerconaFingerprint.fingerprint("select * from t where i=1 order by a, b ASC, d DESC, e asc"));
    }

    /** {@code TestFingerprintOrderBy}: Remove ASC from spacey ORDER BY */
    @Test
    void orderBy_removesAscFromSpacey() {
        assertEquals("select * from t where i=? order by a, b, d desc, e",
                PerconaFingerprint.fingerprint("select * from t where i=1      order            by\n"
                        + "\t\t\t  a,  b          ASC, d    DESC,\n"
                        + "\n"
                        + "\t\t\t\t\t\t\t\t\t e asc"));
    }

    /** {@code TestFingerprintOneLineComments}: Removes one-line comments in fingerprints */
    @Test
    void oneLineComments_removesComment() {
        assertEquals("select foo", PerconaFingerprint.fingerprint("select \n-- bar\n foo"));
    }

    /** {@code TestFingerprintOneLineComments}: without mushing things together */
    @Test
    void oneLineComments_removesCommentWithoutMushing() {
        assertEquals("select foo,foo", PerconaFingerprint.fingerprint("select foo-- bar\n,foo"));
    }

    /** {@code TestFingerprintOneLineComments}: multi-line comment followed by 'space' and '/' */
    @Test
    void oneLineComments_multiLineCommentFollowedBySlash() {
        assertEquals("select * from table", PerconaFingerprint.fingerprint("/* /e */ select * from table\n"));
    }

    /** {@code TestFingerprintOneLineComments}: multi-line comment immediately followed by '/' */
    @Test
    void oneLineComments_multiLineCommentImmediatelyFollowedBySlash() {
        assertEquals("select * from table", PerconaFingerprint.fingerprint("/*/this/is/also/a/comment*/ select * from table\n"));
    }

    /** {@code TestFingerprintOneLineComments}: one-line EOL comments */
    @Test
    void oneLineComments_eolComment() {
        assertEquals("select foo", PerconaFingerprint.fingerprint("select foo -- bar\n"));
    }

    /** {@code TestFingerprintOneLineComments}: one-line # hash comments */
    @Test
    void oneLineComments_hashComments() {
        String q = "### Channels ###\n\t\t\t\t\tSELECT sourcetable, IF(f.lastcontent = 0, f.lastupdate, f.lastcontent) AS lastactivity,\n"
                + "\t\t\t\t\tf.totalcount AS activity, type.class AS type,\n"
                + "\t\t\t\t\t(f.nodeoptions \u0026 512) AS noUnsubscribe\n"
                + "\t\t\t\t\tFROM node AS f\n"
                + "\t\t\t\t\tINNER JOIN contenttype AS type ON type.contenttypeid = f.contenttypeid \n"
                + "\n"
                + "\t\t\t\t\tINNER JOIN subscribed AS sd ON sd.did = f.nodeid AND sd.userid = 15965\n"
                + " UNION  ALL \n"
                + "\n"
                + "\t\t\t\t\t### Users ###\n"
                + "\t\t\t\t\tSELECT f.name AS title, f.userid AS keyval, 'user' AS sourcetable, IFNULL(f.lastpost, f.joindate) AS lastactivity,\n"
                + "\t\t\t\t\tf.posts as activity, 'Member' AS type,\n"
                + "\t\t\t\t\t0 AS noUnsubscribe\n"
                + "\t\t\t\t\tFROM user AS f\n"
                + "\t\t\t\t\tINNER JOIN userlist AS ul ON ul.relationid = f.userid AND ul.userid = 15965\n"
                + "\t\t\t\t\tWHERE ul.type = 'f' AND ul.aq = 'yes'\n"
                + " ORDER BY title ASC LIMIT 100";
        assertEquals("select sourcetable, if(f.lastcontent = ?, f.lastupdate, f.lastcontent) as lastactivity, "
                + "f.totalcount as activity, type.class as type, (f.nodeoptions & ?) as nounsubscribe from node as f "
                + "inner join contenttype as type on type.contenttypeid = f.contenttypeid "
                + "inner join subscribed as sd on sd.did = f.nodeid and sd.userid = ? union all "
                + "select f.name as title, f.userid as keyval, ? as sourcetable, ifnull(f.lastpost, f.joindate) as lastactivity, "
                + "f.posts as activity, ? as type, ? as nounsubscribe from user as f "
                + "inner join userlist as ul on ul.relationid = f.userid and ul.userid = ? "
                + "where ul.type = ? and ul.aq = ? order by title limit ?", PerconaFingerprint.fingerprint(q));
    }

    /** {@code TestFingerprintTricky}: Full hex can look like an ident if not for the leading 0x. */
    @Test
    void tricky_hexLiteral() {
        assertEquals("select c from t where id=?", PerconaFingerprint.fingerprint("SELECT c FROM t WHERE id=0xdeadbeaf"));
    }

    /** {@code TestFingerprintTricky}: Caused a crash. */
    @Test
    void tricky_oneEqualsOne() {
        assertEquals("select * from t where ?=? and id=?",
                PerconaFingerprint.fingerprint("SELECT *    FROM t WHERE 1=1 AND id=1"));
    }

    /** {@code TestFingerprintTricky}: Caused a crash. */
    @Test
    void tricky_caseWhenWithDates() {
        assertEquals("select `db`.*, (case when (`date_start` <= ? and `date_end` >= ?) then ? "
                + "when (`date_start` > ? and `date_end` > ?) then ? else ? end) as `status` "
                + "from `foo` as `db` where (a_b in(?+))",
                PerconaFingerprint.fingerprint("SELECT `db`.*, (CASE WHEN (`date_start` <=  '2014-09-10 09:17:59' "
                        + "AND `date_end` >=  '2014-09-10 09:17:59') THEN 'open' "
                        + "WHEN (`date_start` >  '2014-09-10 09:17:59' AND `date_end` >  '2014-09-10 09:17:59') THEN 'tbd' "
                        + "ELSE 'none' END) AS `status` FROM `foo` AS `db` WHERE (a_b in ('1', '10101'))"));
    }

    /** {@code TestFingerprintTricky}: VALUES() after ON DUPE KEY is not the same as VALUES() for INSERT. */
    @Test
    void tricky_valuesAfterOnDuplicateKey() {
        assertEquals("insert into t values(?+) on duplicate key update query_count=coalesce(query_count, ?) + values(query_count)",
                PerconaFingerprint.fingerprint("insert into t values (1) on duplicate key update "
                        + "query_count=COALESCE(query_count, 0) + VALUES(query_count)"));
    }

    /** {@code TestFingerprintTricky} */
    @Test
    void tricky_onDuplicateKeyWithTab() {
        assertEquals("insert into t values(?+) on duplicate key update query_count=?",
                PerconaFingerprint.fingerprint("insert into t values (1), (2), (3)\n\n\ton duplicate key update query_count=1"));
    }

    /** {@code TestFingerprintTricky} */
    @Test
    void tricky_informationSchemaQuery() {
        assertEquals("select t.table_schema,t.table_name,engine from information_schema.tables t "
                + "inner join information_schema.columns c on t.table_schema=c.table_schema and t.table_name=c.table_name "
                + "group by t.table_schema,t.table_name having sum(if(column_key in(?+),?,?))=?",
                PerconaFingerprint.fingerprint("select  t.table_schema,t.table_name,engine  from information_schema.tables t  "
                        + "inner join information_schema.columns c  on t.table_schema=c.table_schema and t.table_name=c.table_name "
                        + "group by t.table_schema,t.table_name having  sum(if(column_key in ('PRI','UNI'),1,0))=0"));
    }

    /** {@code TestFingerprintTricky}: Empty value list is valid SQL. */
    @Test
    void tricky_emptyValueList() {
        assertEquals("insert into t () values()", PerconaFingerprint.fingerprint("INSERT INTO t () VALUES ()"));
    }

    /** {@code TestFingerprintTricky} */
    @Test
    void tricky_trailingCommentWithSlash() {
        assertEquals("select * from table where field = ?",
                PerconaFingerprint.fingerprint("SELECT * FROM table WHERE field = 'value' /*arbitrary/31*/ "));
    }

    /** {@code TestFingerprintTricky} */
    @Test
    void tricky_trailingComment() {
        assertEquals("select * from table where field = ?",
                PerconaFingerprint.fingerprint("SELECT * FROM table WHERE field = 'value' /*arbitrary31*/ "));
    }

    /** {@code TestNumbersInFunctions} */
    @Test
    void numbersInFunctions() {
        assertEquals("select sleep(?) from test.n", PerconaFingerprint.fingerprint("select sleep(2) from test.n"));
    }

    /** {@code TestId} */
    @Test
    void id_helloWorld() {
        assertEquals("93CB22BB8F5ACDC3", PerconaFingerprint.id("hello world"));
    }

    /** {@code TestId} */
    @Test
    void id_longFingerprint() {
        assertEquals("DB9EF18846547B8C", PerconaFingerprint.id(
                "select sourcetable, if(f.lastcontent = ?, f.lastupdate, f.lastcontent) as lastactivity, "
                + "f.totalcount as activity, type.class as type, (f.nodeoptions & ?) as nounsubscribe from node as f "
                + "inner join contenttype as type on type.contenttypeid = f.contenttypeid "
                + "inner join subscribed as sd on sd.did = f.nodeid and sd.userid = ? union all "
                + "select f.name as title, f.userid as keyval, ? as sourcetable, ifnull(f.lastpost, f.joindate) as lastactivity, "
                + "f.posts as activity, ? as type, ? as nounsubscribe from user as f "
                + "inner join userlist as ul on ul.relationid = f.userid and ul.userid = ? "
                + "where ul.type = ? and ul.aq = ? order by title limit ?"));
    }

    /** {@code TestId} */
    @Test
    void id_shortFingerprint() {
        assertEquals("7F7D57ACDD8A346E", PerconaFingerprint.id("select sleep(?) from n"));
    }

    /** {@code TestFingerprintPanicChallenge1} */
    @Test
    void panicChallenge1_emptyStrings() {
        assertEquals("select ? ? ?", PerconaFingerprint.fingerprint("SELECT '' '' ''"));
    }

    /** {@code TestFingerprintPanicChallenge1} */
    @Test
    void panicChallenge1_emptyStringsFromTable() {
        assertEquals("select ? ? ? from kamil", PerconaFingerprint.fingerprint("SELECT '' '' '' FROM kamil"));
    }

    /** {@code TestFingerprintPanicChallenge2} */
    @Test
    void panicChallenge2_strings() {
        assertEquals("select ? ? ? ?", PerconaFingerprint.fingerprint("SELECT 'a' 'b' 'c' 'd'"));
    }

    /** {@code TestFingerprintPanicChallenge2} */
    @Test
    void panicChallenge2_stringsFromTable() {
        assertEquals("select ? ? ? ? from kamil", PerconaFingerprint.fingerprint("SELECT 'a' 'b' 'c' 'd' FROM kamil"));
    }

    /** {@code TestFingerprintDashesInNames} */
    @Test
    void dashesInNames_backtickIdentifiers() {
        assertEquals("select field from `master-db-1`.`table-1` order by id, ?;",
                PerconaFingerprint.fingerprint("select field from `master-db-1`.`table-1` order by id, ?;"));
    }

    /** {@code TestFingerprintDashesInNames} */
    @Test
    void dashesInNames_leadingDashes() {
        assertEquals("select field from `-master-db-1`.`-table-1-` order by id, ?;",
                PerconaFingerprint.fingerprint("select field from `-master-db-1`.`-table-1-` order by id, ?;"));
    }

    /** {@code TestFingerprintDashesInNames} */
    @Test
    void dashesInNames_benchmark() {
        assertEquals("select benchmark(?, pow(rand(), rand())), ? from "
                + "`-hj-7d6-shdj5-7jd-kf-g988h-`.`-aaahj-7d6-shdj5-7&^%$jd-kf-g988h-9+4-5*6ab-`",
                PerconaFingerprint.fingerprint("SELECT BENCHMARK(100000000, pow(rand(), rand())), 1 FROM "
                        + "`-hj-7d6-shdj5-7jd-kf-g988h-`.`-aaahj-7d6-shdj5-7&^%$jd-kf-g988h-9+4-5*6ab-`"));
    }

    /** {@code TestFingerprintKeywords}: values is a keyword but value is not. */
    @Test
    void keywords_valueColumn() {
        assertEquals("select name, value from variable", PerconaFingerprint.fingerprint("SELECT name, value FROM variable"));
    }

    /** {@code TestFingerprintUseIndex} */
    @Test
    void useIndex() {
        assertEquals("select ? as one from calls use index(index_name)",
                PerconaFingerprint.fingerprint("SELECT \t1 AS one FROM calls USE INDEX(index_name)"));
    }

    /** {@code TestFingerprintWithNumberInDbName} with ReplaceNumbersInWords=true */
    @Test
    void numberInDbName_org() {
        assertEquals("select c from org?.t where id=?",
                PerconaFingerprint.fingerprint("SELECT c FROM org235.t WHERE id=0xdeadbeaf", true));
    }

    /** {@code TestFingerprintWithNumberInDbName} with ReplaceNumbersInWords=true */
    @Test
    void numberInDbName_createDatabase() {
        assertEquals("create database org?_percona? collate ?",
                PerconaFingerprint.fingerprint("CREATE DATABASE org235_percona345 COLLATE 'utf8_general_ci'", true));
    }

    /** {@code TestFingerprintWithNumberInDbName} with ReplaceNumbersInWords=true */
    @Test
    void numberInDbName_underscores() {
        assertEquals("select foo_? from foo_?_?", PerconaFingerprint.fingerprint("select foo_1 from foo_2_3", true));
    }

    /** {@code TestFingerprintWithNumberInDbName} with ReplaceNumbersInWords=true */
    @Test
    void numberInDbName_rt5min() {
        assertEquals("select * from prices.rt_?min where id=?",
                PerconaFingerprint.fingerprint("SELECT * FROM prices.rt_5min where id=1", true));
    }

    /** {@code TestFingerprintWithNumberInDbName} with ReplaceNumbersInWords=true: prefixes are not supported. */
    @Test
    void numberInDbName_prefixNotReplaced() {
        assertEquals("select 123foo from 123foo", PerconaFingerprint.fingerprint("select 123foo from 123foo", true));
    }

    /** {@code TestFingerprintMaxExecTimeWithBackticks} */
    @Test
    void maxExecTime_withBackticks() {
        String q = "/* test-test-5775b87c5d-fczwg|@test-test|test-test|internal|/internal/test|test-test */\n\n"
                + "  SELECT /*+ MAX_EXECUTION_TIME(7995) */ `id`, `domain`, `city_id`, `name`, `polygon`, `state`, `translations` AS `translations`\n"
                + "  FROM `area`\n"
                + "  WHERE `state` IN ('active', 'disabled', 'removed') AND `domain` = 'test'";
        assertEquals("select `id`, `domain`, `city_id`, `name`, `polygon`, `state`, `translations` as `translations` "
                + "from `area` where `state` in(?+) and `domain` = ?", PerconaFingerprint.fingerprint(q));
    }

    /** {@code TestFingerprintMaxExecTimeNoBackticks} */
    @Test
    void maxExecTime_noBackticks() {
        String q = "/* test-test-5775b87c5d-fczwg|@test-test|test-test|internal|/internal/test|test-test */\n\n"
                + "  SELECT /*+ MAX_EXECUTION_TIME(7995) */ id, domain, city_id, name, polygon, state, translations AS translations\n"
                + "  FROM area\n"
                + "  WHERE state IN ('active', 'disabled', 'removed') AND domain = 'test'";
        assertEquals("select id, domain, city_id, name, polygon, state, translations as translations "
                + "from area where state in(?+) and domain = ?", PerconaFingerprint.fingerprint(q));
    }
}
