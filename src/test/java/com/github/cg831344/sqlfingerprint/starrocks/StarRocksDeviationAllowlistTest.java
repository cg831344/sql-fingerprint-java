package com.github.cg831344.sqlfingerprint.starrocks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import com.github.cg831344.sqlfingerprint.Baseline60Test;
import com.github.cg831344.sqlfingerprint.PerconaFingerprint;

/**
 * Allow-list of permitted differences between STARROCKS_V1 and the compatible
 * core. All 60 baseline cases run through both algorithms; the extension may
 * differ from the Percona result only for the cases listed here, and every
 * listed case must actually differ.
 */
class StarRocksDeviationAllowlistTest {
    /** Cases where an arrow or an array literal makes STARROCKS_V1 deviate. */
    static final Set<String> ALLOWED_DIFFERENCES = new HashSet<>(Arrays.asList(
            "arrow", "arrowcompact", "json", "json2", "lambda", "lambda2", "nested", "simple-lambda",
            "simple-lambda-real", "array1", "array2", "array-map", "array-map2"));

    @TestFactory
    Iterable<DynamicTest> deviationsAreLimitedToTheAllowList() throws Exception {
        Set<DynamicTest> tests = new java.util.LinkedHashSet<>();
        for (Baseline60Test.Fixture f : Baseline60Test.loadFixtures().values()) {
            tests.add(DynamicTest.dynamicTest(f.name, () -> {
                String percona = PerconaFingerprint.fingerprint(f.sql, f.replaceNumbersInWords);
                StarRocksFingerprint.Result sr = StarRocksFingerprint.analyze(f.sql, f.replaceNumbersInWords);
                String starRocks = sr.fingerprint().orElse(null);
                if (ALLOWED_DIFFERENCES.contains(f.name)) {
                    assertNotEquals(percona, starRocks, "listed as deviating but identical: " + f.name);
                } else {
                    assertEquals(percona, starRocks, "deviation outside the allow-list: " + f.name);
                }
            }));
        }
        assertTrue(tests.size() >= 60);
        return tests;
    }
}
