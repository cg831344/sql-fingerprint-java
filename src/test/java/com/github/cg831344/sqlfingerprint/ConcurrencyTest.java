package com.github.cg831344.sqlfingerprint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.github.cg831344.sqlfingerprint.differential.RandomSqlGenerator;
import com.github.cg831344.sqlfingerprint.starrocks.StarRocksFingerprint;
import com.github.cg831344.sqlfingerprint.starrocks.StarRocksFingerprint.Result;

/**
 * Multi-thread consistency: the same input always yields the same output, and
 * the {@code replaceNumbersInWords} switch of one call never leaks into
 * concurrent calls.
 */
class ConcurrencyTest {
    private static final int THREADS = 8;
    private static final int ITERATIONS = 200;

    @Test
    void concurrentCallsAreConsistent() throws Exception {
        List<String> corpus = new ArrayList<>();
        for (Baseline60Test.Fixture f : Baseline60Test.loadFixtures().values()) {
            corpus.add(f.sql);
        }
        corpus.addAll(new RandomSqlGenerator(RandomSqlGenerator.SEED + 7).generate(400));
        corpus.add("SELECT c FROM org235.t WHERE id=0xdeadbeaf");
        corpus.add("select a in(1) and b in(2)");

        final String[] sqls = corpus.toArray(new String[0]);
        final String[][] expected = new String[2][sqls.length];
        final Result[] expectedStarRocks = new Result[sqls.length];
        for (int i = 0; i < sqls.length; i++) {
            expected[0][i] = quiet(sqls[i], false);
            expected[1][i] = quiet(sqls[i], true);
            expectedStarRocks[i] = StarRocksFingerprint.analyze(sqls[i]);
        }

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        List<String> failures = new CopyOnWriteArrayList<>();
        List<Future<Integer>> futures = new ArrayList<>();
        for (int t = 0; t < THREADS; t++) {
            final int thread = t;
            futures.add(pool.submit((Callable<Integer>) () -> {
                int checked = 0;
                for (int it = 0; it < ITERATIONS; it++) {
                    int i = (thread * 31 + it * 7) % sqls.length;
                    boolean replace = ((thread + it) & 1) == 1;
                    String actual = quiet(sqls[i], replace);
                    String want = expected[replace ? 1 : 0][i];
                    if (!want.equals(actual)) {
                        failures.add("thread " + thread + " replace=" + replace + " expected " + quote(want) + " got "
                                + quote(actual));
                    }
                    Result sr = StarRocksFingerprint.analyze(sqls[i]);
                    if (!expectedStarRocks[i].equals(sr)) {
                        failures.add("thread " + thread + " STARROCKS_V1 result differs for input " + quote(sqls[i]));
                    }
                    if (sr.isReliable() != sr.aggregationKey().isPresent()) {
                        failures.add("aggregation key presence does not match status");
                    }
                    checked++;
                }
                return checked;
            }));
        }
        long total = 0;
        for (Future<Integer> f : futures) {
            total += f.get(5, TimeUnit.MINUTES);
        }
        pool.shutdown();
        assertEquals((long) THREADS * ITERATIONS, total, "all iterations ran");
        assertEquals(0, failures.size(), String.join("\n", failures));
    }

    /** Fingerprint or the panic marker; inputs that make upstream fail must do so on every thread. */
    private static String quiet(String sql, boolean replace) {
        try {
            return PerconaFingerprint.fingerprint(sql, replace);
        } catch (UpstreamPanicException e) {
            return "<upstream panic>";
        }
    }

    private static String quote(String s) {
        return "\"" + s.replace("\n", "\\n") + "\"";
    }
}
