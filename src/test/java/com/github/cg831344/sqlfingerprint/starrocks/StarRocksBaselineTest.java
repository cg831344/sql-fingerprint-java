package com.github.cg831344.sqlfingerprint.starrocks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import com.github.cg831344.sqlfingerprint.Baseline60Test;
import com.github.cg831344.sqlfingerprint.PerconaFingerprint;

/** Both entry points must agree on text and ID for every baseline query. */
class StarRocksBaselineTest {
    @TestFactory
    Iterable<DynamicTest> sameResultsForBothEntryPoints() throws Exception {
        Set<DynamicTest> tests = new java.util.LinkedHashSet<>();
        for (Baseline60Test.Fixture f : Baseline60Test.loadFixtures().values()) {
            tests.add(DynamicTest.dynamicTest(f.name, () -> {
                String percona = PerconaFingerprint.fingerprint(f.sql, f.replaceNumbersInWords);
                StarRocksFingerprint.Result sr = StarRocksFingerprint.analyze(f.sql, f.replaceNumbersInWords);
                assertEquals(percona, sr.fingerprint().orElse(null), f.name);
                assertEquals(PerconaFingerprint.id(percona), sr.queryId().orElse(null), f.name);
            }));
        }
        assertTrue(tests.size() >= 60);
        return tests;
    }
}
