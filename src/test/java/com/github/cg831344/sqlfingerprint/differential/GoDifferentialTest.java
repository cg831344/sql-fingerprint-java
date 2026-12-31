package com.github.cg831344.sqlfingerprint.differential;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.github.cg831344.sqlfingerprint.Baseline60Test;
import com.github.cg831344.sqlfingerprint.Baseline60Test.Fixture;
import com.github.cg831344.sqlfingerprint.PerconaFingerprint;
import com.github.cg831344.sqlfingerprint.UpstreamPanicException;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Differential test against the pinned Go implementation.
 *
 * <p>A fixed-seed corpus (the 60 baseline cases plus generated inputs covering
 * Chinese text, emoji, escapes, lists, comments, nesting, malformed input and
 * length boundaries) is sent through {@code verification/differential/probe_recover.go},
 * which calls the upstream {@code query.Fingerprint}/{@code query.Id} and recovers
 * from panics per case. Every case is then computed with the Java port and
 * compared: fingerprint text, query ID, and panic behaviour.</p>
 *
 * <p>The test needs the Go toolchain and network access to fetch the pinned
 * module on first use. Without Go it is reported as skipped, never as passed.
 * The Go executable can be chosen with {@code -Dsqlfingerprint.go=/path/to/go}
 * and its GOROOT with {@code -Dsqlfingerprint.goroot=/path/to/goroot}.</p>
 */
class GoDifferentialTest {
    /** Number of generated cases. Keep in sync with docs/VERIFICATION.md. */
    static final int RANDOM_CASES = 3000;

    private static final long GO_TIMEOUT_SECONDS = 600;

    static final class GoResult {
        String fingerprint;
        String id;
        boolean panic;
    }

    @Test
    void javaMatchesGoOnSeededCorpus() throws Exception {
        String goExecutable = System.getProperty("sqlfingerprint.go", "go");
        Path goroot = Paths.get(System.getProperty("sqlfingerprint.goroot", ""));
        Path probeDir = Paths.get(System.getProperty("basedir", "."), "verification", "differential").toAbsolutePath();
        if (!Files.isRegularFile(probeDir.resolve("probe_recover.go"))) {
            Assumptions.abort("differential probe not found at " + probeDir + "; skipping Go differential test");
        }
        if (!isGoAvailable(goExecutable)) {
            Assumptions.abort("Go toolchain '" + goExecutable + "' is not available; skipping Go differential test");
        }

        Map<String, Fixture> corpus = new LinkedHashMap<>();
        for (Fixture f : Baseline60Test.loadFixtures().values()) {
            corpus.put(f.name, f);
        }
        List<String> generated = new RandomSqlGenerator(RandomSqlGenerator.SEED).generate(RANDOM_CASES);
        for (int i = 0; i < generated.size(); i++) {
            String sql = generated.get(i);
            boolean replace = (i & 1) == 1; // alternate the switch on generated cases
            corpus.put("gen-" + i, new Fixture("gen-" + i, sql, replace));
        }
        // Edge inputs that the generator only produces by chance are added explicitly.
        int edge = 0;
        for (String sql : new String[] {
                "select a in(1)", "select a in(1) and b in(2)", "insert into t values(1) values(2)",
                "select a in (1) and b in (2)", "SELECT data->'name' FROM users", "SELECT data ->> 'name' FROM users",
                "select array_map(x -> x + 1, [1,2,3])", "select [1,2,3]", "select [-1,-2]",
                "select * from t where a='unfinished", "select /* unterminated", "select `unterminated",
                "select a in(1) from t", "select a in(1) and b in(2) and c in(3)", "select a values(1)",
                "select a value(1)", "select a in(1) -- c", "select a in(1,2)", "select a in('x')",
                "select a in(x)", "select a in(select b)", "select a in(select b from c) and d in(1)",
                "select a in(1)\u0000", "SELECT A IN(1)", "select a in(1)/* x */",
                "\u0000", "select a\u0000b from t", "administrator command: Init DB", "use db01", "call proc(1,2)",
                "SELECT '' '' ''", "select foo-- bar\n,foo", "select \n-- bar\n foo", "SELECT İN x FROM t",
                "SELECT K FROM t", "select 𞤀𞤀 from t", "select \uD83C\uDF50 from t" }) {
            corpus.put("edge-" + edge, new Fixture("edge-" + edge++, sql, false));
        }

        Map<String, GoResult> goResults = runGoProbe(goExecutable, goroot, probeDir, corpus);
        assertEquals(corpus.size(), goResults.size(), "Go probe returned a different number of cases");

        int textDiffs = 0;
        int idDiffs = 0;
        int goPanicJavaOk = 0;
        int goOkJavaPanic = 0;
        int bothPanic = 0;
        List<String> report = new ArrayList<>();
        for (Map.Entry<String, Fixture> e : corpus.entrySet()) {
            Fixture f = e.getValue();
            GoResult g = goResults.get(f.name);
            String javaFingerprint = null;
            boolean javaPanic = false;
            try {
                javaFingerprint = PerconaFingerprint.fingerprint(f.sql, f.replaceNumbersInWords);
            } catch (UpstreamPanicException ex) {
                javaPanic = true;
            }
            if (g.panic && javaPanic) {
                bothPanic++;
                continue;
            }
            if (g.panic != javaPanic) {
                if (g.panic) {
                    goPanicJavaOk++;
                    report.add("go panic / java ok     [" + f.name + "] replace=" + f.replaceNumbersInWords
                            + " java=" + quote(javaFingerprint) + " sql=" + quote(f.sql));
                } else {
                    goOkJavaPanic++;
                    report.add("go ok / java panic     [" + f.name + "] replace=" + f.replaceNumbersInWords
                            + " go=" + quote(g.fingerprint) + " sql=" + quote(f.sql));
                }
                continue;
            }
            if (!g.fingerprint.equals(javaFingerprint)) {
                textDiffs++;
                report.add("fingerprint text diff  [" + f.name + "] replace=" + f.replaceNumbersInWords
                        + "\n    go  =" + quote(g.fingerprint) + "\n    java=" + quote(javaFingerprint)
                        + "\n    sql =" + quote(f.sql));
                continue;
            }
            String javaId = PerconaFingerprint.id(javaFingerprint);
            if (!g.id.equals(javaId)) {
                idDiffs++;
                report.add("id diff                [" + f.name + "] go=" + g.id + " java=" + javaId + " sql="
                        + quote(f.sql));
            }
        }

        int total = corpus.size();
        int mismatches = textDiffs + idDiffs + goPanicJavaOk + goOkJavaPanic;
        StringBuilder summary = new StringBuilder();
        summary.append("\n=== Go vs Java differential report ===\n");
        summary.append("go executable      : ").append(goExecutable).append('\n');
        summary.append("denominator (cases): ").append(total).append(" (60 baseline + ").append(RANDOM_CASES)
                .append(" generated + ").append(edge).append(" edge)\n");
        summary.append("matching           : ").append(total - mismatches).append(" (of which both panic: ")
                .append(bothPanic).append(")\n");
        summary.append("fingerprint diffs  : ").append(textDiffs).append('\n');
        summary.append("id diffs           : ").append(idDiffs).append('\n');
        summary.append("go panic / java ok : ").append(goPanicJavaOk).append('\n');
        summary.append("go ok / java panic : ").append(goOkJavaPanic).append('\n');
        summary.append("crashes            : 0 (probe recovered; see panic counts)\n");
        summary.append("skipped            : 0\n");
        for (String line : report) {
            summary.append("  ").append(line).append('\n');
        }
        System.out.println(summary);
        assertEquals(0, mismatches, summary.toString());
        assertTrue(total > 0);
    }

    private static boolean isGoAvailable(String goExecutable) {
        try {
            Process p = new ProcessBuilder(goExecutable, "version").redirectErrorStream(true).start();
            byte[] out = drain(p.getInputStream());
            return p.waitFor(60, TimeUnit.SECONDS) && p.exitValue() == 0
                    && new String(out, StandardCharsets.UTF_8).startsWith("go version");
        } catch (Exception e) {
            return false;
        }
    }

    private static Map<String, GoResult> runGoProbe(String goExecutable, Path goroot, Path probeDir,
            Map<String, Fixture> corpus) throws Exception {
        Gson gson = new Gson();
        StringBuilder input = new StringBuilder();
        for (Fixture f : corpus.values()) {
            JsonObject o = new JsonObject();
            o.addProperty("name", f.name);
            o.addProperty("sql", f.sql);
            o.addProperty("replaceNumbersInWords", f.replaceNumbersInWords);
            input.append(gson.toJson(o)).append('\n');
        }
        ProcessBuilder pb = new ProcessBuilder(goExecutable, "run", "-mod=readonly", "probe_recover.go");
        pb.directory(probeDir.toFile());
        pb.redirectErrorStream(false);
        if (goroot.toString().length() > 0) {
            pb.environment().put("GOROOT", goroot.toString());
        }
        Process p = pb.start();
        final byte[] inputBytes = input.toString().getBytes(StandardCharsets.UTF_8);
        // The probe answers line by line, so stdin must be written concurrently
        // with reading stdout; otherwise both pipes fill up and deadlock.
        java.io.OutputStream stdin = p.getOutputStream();
        Thread writer = new Thread(() -> {
            try {
                stdin.write(inputBytes);
            } catch (IOException e) {
                // the process may have exited early; the exit code is checked below
            } finally {
                try {
                    stdin.close();
                } catch (IOException ignored) {
                    // nothing useful to do
                }
            }
        }, "go-probe-stdin");
        writer.start();
        byte[] stderr;
        java.util.concurrent.atomic.AtomicReference<byte[]> errOut = new java.util.concurrent.atomic.AtomicReference<>(
                new byte[0]);
        Thread errReader = new Thread(() -> {
            try {
                errOut.set(drain(p.getErrorStream()));
            } catch (IOException e) {
                errOut.set(("stderr: " + e).getBytes(StandardCharsets.UTF_8));
            }
        }, "go-probe-stderr");
        errReader.start();
        byte[] stdout = drain(p.getInputStream());
        writer.join(TimeUnit.MINUTES.toMillis(5));
        errReader.join(TimeUnit.MINUTES.toMillis(5));
        stderr = errOut.get();
        if (!p.waitFor(GO_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            fail("Go probe did not finish within " + GO_TIMEOUT_SECONDS + "s");
        }
        assertEquals(0, p.exitValue(), "Go probe failed: " + new String(stderr, StandardCharsets.UTF_8));

        Map<String, GoResult> results = new LinkedHashMap<>();
        for (String line : new String(stdout, StandardCharsets.UTF_8).split("\n")) {
            if (line.isEmpty()) {
                continue;
            }
            JsonObject o = JsonParser.parseString(line).getAsJsonObject();
            GoResult r = new GoResult();
            r.fingerprint = o.has("fingerprint") ? o.get("fingerprint").getAsString() : "";
            r.id = o.has("id") ? o.get("id").getAsString() : "";
            r.panic = o.has("panic") && o.get("panic").getAsBoolean();
            results.put(o.get("name").getAsString(), r);
        }
        return results;
    }

    private static byte[] drain(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static String quote(String s) {
        return s == null ? "null" : "\"" + s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r")
                .replace("\t", "\\t").replace("\u0000", "\\0") + "\"";
    }
}
