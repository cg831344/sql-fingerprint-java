package com.github.cg831344.sqlfingerprint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Fixed acceptance test: the 60 synthetic cases recorded from the pinned Go
 * implementation. Cases are read from {@code cases.jsonl}, aligned with
 * {@code expected.jsonl} by name, and the fingerprint is compared as UTF-8
 * bytes together with the query ID.
 *
 * <p>The fixtures are copies of the verification package; this test never
 * regenerates them.</p>
 */
public class Baseline60Test {
    static final int CASE_COUNT = 60;

    public static final class Fixture {
        public final String name;
        public final String sql;
        public final boolean replaceNumbersInWords;
        String fingerprint;
        String id;

        public Fixture(String name, String sql, boolean replaceNumbersInWords) {
            this.name = name;
            this.sql = sql;
            this.replaceNumbersInWords = replaceNumbersInWords;
        }
    }

    /** Loads cases and expectations, keyed by name, asserting the files line up. */
    public static Map<String, Fixture> loadFixtures() throws IOException {
        Map<String, Fixture> fixtures = new LinkedHashMap<>();
        try (BufferedReader r = open("cases.jsonl")) {
            String line;
            while ((line = r.readLine()) != null) {
                JsonObject o = JsonParser.parseString(line).getAsJsonObject();
                String name = o.get("name").getAsString();
                Fixture f = new Fixture(name, o.get("sql").getAsString(), o.get("replaceNumbersInWords").getAsBoolean());
                assertEquals(null, fixtures.put(name, f), "duplicate case name: " + name);
            }
        }
        int expectedLines = 0;
        try (BufferedReader r = open("expected.jsonl")) {
            String line;
            while ((line = r.readLine()) != null) {
                expectedLines++;
                JsonObject o = JsonParser.parseString(line).getAsJsonObject();
                String name = o.get("name").getAsString();
                Fixture f = fixtures.get(name);
                assertNotNull(f, "expected.jsonl has a case that cases.jsonl does not: " + name);
                assertEquals(f.sql, o.get("sql").getAsString(), "sql differs between cases.jsonl and expected.jsonl: " + name);
                assertEquals(f.replaceNumbersInWords, o.get("replaceNumbersInWords").getAsBoolean(),
                        "replaceNumbersInWords differs: " + name);
                f.fingerprint = o.get("fingerprint").getAsString();
                f.id = o.get("id").getAsString();
            }
        }
        assertEquals(CASE_COUNT, fixtures.size(), "number of cases");
        assertEquals(CASE_COUNT, expectedLines, "number of expected lines");
        for (Fixture f : fixtures.values()) {
            assertNotNull(f.fingerprint, "cases.jsonl has a case that expected.jsonl does not: " + f.name);
        }
        // Keep the original Go fixtures intact. Only the corrected arrows and
        // arrays have explicit Java expectations in this corpus.
        try (BufferedReader r = open("java-v2.tsv")) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] fields = line.split("\t", 3);
                Fixture f = fixtures.get(fields[0]);
                assertNotNull(f, fields[0]);
                assertTrue(!f.fingerprint.equals(fields[2]), "redundant override: " + f.name);
                f.id = fields[1];
                f.fingerprint = fields[2];
            }
        }
        return fixtures;
    }

    private static BufferedReader open(String resource) {
        InputStream in = Baseline60Test.class.getResourceAsStream("/baseline/" + resource);
        assertNotNull(in, "missing test resource " + resource);
        return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    @TestFactory
    List<DynamicTest> baselineCases() throws IOException {
        Map<String, Fixture> fixtures = loadFixtures();
        List<DynamicTest> tests = new ArrayList<>();
        for (Fixture f : fixtures.values()) {
            tests.add(dynamicTest(f.name, () -> {
                String actual = PerconaFingerprint.fingerprint(f.sql, f.replaceNumbersInWords);
                assertEquals(f.fingerprint, actual, "fingerprint text");
                assertTrue(Arrays.equals(f.fingerprint.getBytes(StandardCharsets.UTF_8),
                        actual.getBytes(StandardCharsets.UTF_8)), "fingerprint UTF-8 bytes");
                String actualId = PerconaFingerprint.id(actual);
                assertEquals(f.id, actualId, "query id");
                assertEquals(f.id, PerconaFingerprint.analyze(f.sql, f.replaceNumbersInWords).queryId(), "analyze id");
            }));
        }
        // A cheap guard against the loop silently running fewer cases than loaded.
        assertEquals(CASE_COUNT, tests.size());
        tests.add(dynamicTest("summary", () -> {
            Set<String> distinctIds = new HashSet<>();
            for (Fixture f : fixtures.values()) {
                distinctIds.add(PerconaFingerprint.id(PerconaFingerprint.fingerprint(f.sql, f.replaceNumbersInWords)));
            }
            assertEquals(42, distinctIds.size(), "distinct ids across the 60 cases");
            assertEquals(Arrays.asList("suffix-on"), fixtures.values().stream()
                    .filter(x -> x.replaceNumbersInWords).map(x -> x.name).collect(Collectors.toList()),
                    "cases with ReplaceNumbersInWords=true");
        }));
        return tests;
    }
}
