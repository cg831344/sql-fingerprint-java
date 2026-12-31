package com.github.cg831344.sqlfingerprint.benchmarks;

import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import com.github.cg831344.sqlfingerprint.PerconaFingerprint;
import com.github.cg831344.sqlfingerprint.starrocks.StarRocksFingerprint;

/**
 * Throughput of the fingerprint algorithms on synthetic statements of
 * different sizes. Results depend on the machine; compare only runs made on
 * the same machine with the same settings.
 */
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@State(Scope.Benchmark)
@Fork(value = 1, jvmArgsAppend = { "-Xms256m", "-Xmx256m" })
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class FingerprintBenchmark {

    @Param({ "short", "medium", "long", "lambda" })
    public String size;

    private String sql;

    @Setup
    public void setUp() {
        switch (size) {
        case "short":
            sql = "SELECT * FROM users WHERE id=1";
            break;
        case "medium":
            sql = "SELECT t.table_schema,t.table_name,engine  from information_schema.tables t  inner join "
                    + "information_schema.columns c  on t.table_schema=c.table_schema and t.table_name=c.table_name "
                    + "group by t.table_schema,t.table_name having  sum(if(column_key in ('PRI','UNI'),1,0))=0";
            break;
        case "lambda":
            sql = "SELECT array_map(x -> x + 1, [1,2,3]), array_filter((x, y) -> x > 10, scores, ids) FROM users WHERE id = 123";
            break;
        default:
            StringBuilder sb = new StringBuilder("SELECT ");
            for (int i = 0; i < 200; i++) {
                sb.append("col").append(i).append(", ");
            }
            sb.append("count(*) FROM db.table").append(" WHERE a = ").append(12345)
                    .append(" AND b IN (1,2,3,4,5,6,7,8,9,10) AND c = 'value with spaces' ")
                    .append("AND d > 100 AND e IS NOT NULL GROUP BY 1, 2, 3 ORDER BY a ASC LIMIT 0,100");
            sql = sb.toString();
            break;
        }
    }

    @Benchmark
    public String perconaFingerprint() {
        return PerconaFingerprint.fingerprint(sql);
    }

    @Benchmark
    public String perconaFingerprintReplaceNumbers() {
        return PerconaFingerprint.fingerprint(sql, true);
    }

    @Benchmark
    public String perconaAnalyze() {
        return PerconaFingerprint.analyze(sql).queryId();
    }

    @Benchmark
    public String starRocksFingerprint() {
        return StarRocksFingerprint.analyze(sql).fingerprint().orElse("");
    }
}
