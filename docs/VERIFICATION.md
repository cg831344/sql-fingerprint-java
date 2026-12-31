# Verification record

## 0.2.0-SNAPSHOT · 2026-12-31

Maven 3.9.16, Go 1.25.12, macOS arm64. A clean offline `mvn clean verify`
passed on Corretto 8, Temurin 11, OpenJDK 17 and OpenJDK 21. Each run
completed 269 tests with no failures, errors or skips. The JMH and Flink
modules also packaged successfully on JDK 11.

- All 90 upstream assertions still pass unchanged. The 60 fixed samples
  have 13 corrected expectations for arrows and arrays in
  [java-v2.tsv](../src/test/resources/baseline/java-v2.tsv). The original
  Go fixtures remain unchanged. Both APIs produce the same 42 distinct
  IDs on this set, with different group membership from 0.1.0.
- Of 3,097 comparisons, 1,242 match Go exactly. V2 differs on 13 fixed
  samples, 15 edge inputs and 1,827 generated inputs. All 19 upstream
  panics return a fingerprint in V2. Many generated inputs combine multiple
  arrows, quotes, operators, comments, arrays and incomplete fragments.
  These counts do not estimate the fraction of production queries affected.
- The [difference snapshot](../verification/differential/java-v2-differences.tsv)
  records case name, Go ID (or `panic`) and Java ID in corpus order. The
  test checks each recorded pair and requires all other results to match
  Go. The snapshot detects further changes. The handwritten expectations
  in `ScannerRegressionTest` check the intended behavior independently.
- An additional local smoke test ran 100,000 random character sequences
  and 30,000 generated inputs (seeds 20260101 through 20260110) without
  exceptions. This checks robustness only.

### Short JMH comparison

Temurin 11, JMH 1.37, `perconaFingerprint`, one fork and one thread, 256 MiB
heap, three 500 ms warmups and four 500 ms measurements with `-prof gc`.
The same benchmark ran with the original 0.1.0 JAR and the V2 JAR. Values
are local means on synthetic inputs. No production logs were tested.

| Input | 0.1.0 ops/ms | V2 ops/ms | 0.1.0 B/op | V2 B/op |
|---|---:|---:|---:|---:|
| short | 2053.6 | 2498.1 | 1160 | 704 |
| medium | 507.9 | 667.0 | 5336 | 3288 |
| long | 55.4 | 101.4 | 47544 | 23560 |
| lambda | 665.1 | 838.6 | 4280 | 2496 |

## 0.1.0 historical results

All results below were produced on 2026-12-31 on one machine and describe that
run only. Environment: macOS (darwin arm64, Apple silicon), Maven 3.9.16, Go
1.25.12 and Go 1.27.2, Python 3.14.8, and four JDKs installed through mise:
Corretto 8 (`1.8.0_502`), Temurin 11 (`11.0.33.1`), OpenJDK 17 (`17.0.2`) and
OpenJDK 21 (`21.0.2`). Network access was needed once to download the pinned
Go module and the test dependencies.

## 1. Upstream baseline (Go)

```
$ cd verification/percona-baseline
$ GOROOT=.../go/1.25.12 go test -count=1 -v github.com/percona/go-mysql/query
--- PASS: TestFingerprintBasic ... (18 top-level functions, 45 named sub-tests)
PASS
ok  	github.com/percona/go-mysql/query

$ GOROOT=.../go/1.25.12 python3 verify.py
Probe complete
expected.jsonl 60 OK
60/60 query IDs independently checked
```

The pinned module is not in the local Go module cache until the first run; Go
fetches it from the module proxy. The source was then diffed against the
older cached revision to confirm the two changes of the pinned commit (the
subquery recursion and the `qi+1 < len(q)` guard).

## 2. Java test suite (JDK 8)

```
$ mvn -B clean verify -Dsqlfingerprint.go=.../go/1.25.12/bin/go -Dsqlfingerprint.goroot=.../go/1.25.12
Tests run: 233, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

| Test class | Tests | What it checks |
|---|---|---|
| `Baseline60Test` | 61 | the 60 recorded cases: fingerprint UTF-8 bytes and ID, aligned by name, plus a summary (42 distinct IDs, only `suffix-on` uses the switch) |
| `upstream.FingerprintBasicTest` | 36 | `TestFingerprintBasic` table |
| `upstream.FingerprintSubqueriesTest` | 9 | `TestFingerprintSubqueries` (8) and `TestFingerprintSystemVariableQueries` (1) |
| `upstream.UpstreamAssertionTests` | 45 | the other 15 upstream test functions, assertion by assertion |
| `differential.GoDifferentialTest` | 1 | Go vs Java on a seeded corpus (see below) |
| `ConcurrencyTest` | 1 | 8 threads × 200 iterations, mixed switch settings, compared with single-threaded results |
| `ApiContractTest` | 9 | null, unpaired surrogates, panic mirroring, `analyze`, `id`, constants |
| `starrocks.StarRocksFingerprintTest` | 11 | extension rules, edge cases, status reasons |
| `starrocks.StarRocksDeviationAllowlistTest` | 60 | both algorithms on all baseline cases; differences only on the allow-list |

## 3. Go vs Java differential corpus

Corpus: the 60 baseline cases, 3000 generated cases (seed `20260721`, generator
`RandomSqlGenerator`; covers Chinese text, emoji, escapes, lists, comments,
nesting, malformed input, length boundaries from 0 to 100000 characters, and
alternating `replaceNumbersInWords`), and 37 explicit edge cases (compact value
lists, arrows, unterminated constructs, NUL, Unicode case-mapping samples).

```
denominator (cases): 3097 (60 baseline + 3000 generated + 37 edge)
matching           : 3097 (of which both panic: 19)
fingerprint diffs  : 0
id diffs           : 0
go panic / java ok : 0
go ok / java panic : 0
crashes            : 0 (probe recovered; see panic counts)
skipped            : 0
```

The same corpus run against Go 1.27.2 also gave 3097/3097.

Without the Go toolchain the differential test is reported as **skipped**
(`Assumptions.abort`), never as passed. When the `go` binary exists but the
probe fails, the test fails.

## 4. Build checks

```
$ mvn -B clean install            -> BUILD SUCCESS (233 tests)
$ mvn -B dependency:tree
com.github.cg831344:sql-fingerprint-java:jar:0.1.0
+- org.junit.jupiter:junit-jupiter:jar:5.10.3:test
\- com.google.code.gson:gson:jar:2.11.0:test
```

No runtime dependency. The JAR contains 12 class files of the library only,
`Automatic-Module-Name: com.github.cg831344.sqlfingerprint`, and every class
has `major version: 52` (Java 8 bytecode). `PerconaFingerprint`,
`GoQueryFingerprint`, `GoUnicodeLower` and `StarRocksFingerprint` were checked
individually with `javap -verbose`.

## 5. JMH (indicative only)

`java -jar benchmarks/target/benchmarks.jar -wi 2 -i 3 -w 1 -r 1`, JDK 8, one
fork, three iterations: these numbers only show the order of magnitude on this
machine. They are not a comparison with any other library.

| Benchmark | short | medium | long (~2 KB) | lambda |
|---|---|---|---|---|
| `perconaFingerprint` ops/ms | 2820 | 341 | 36 | 546 |
| `perconaAnalyze` (fingerprint + MD5 ID) ops/ms | 1787 | 308 | 32 | 518 |
| `starRocksFingerprint` ops/ms | 1772 | 303 | 32 | 502 |

## 6. Stand-alone modules

- `benchmarks/`: `mvn -f benchmarks/pom.xml package` builds `benchmarks.jar`; the benchmark list was verified with `-l`.
- `examples/flink/`: `mvn -f examples/flink/pom.xml package` compiles against Flink 1.18.1 (`provided`) and builds `flink-example.jar`. The function was not executed on a Flink cluster or in a mini-cluster.

## 7. JDK matrix

The same command (`mvn -B clean verify` with the Go differential test enabled)
was run once per JDK on this machine. There is no continuous integration; the
GitHub Actions workflow was removed because the repository has no CI minutes.

| JDK | Build | Tests | Go differential | Compile mode | Bytecode |
|---|---|---|---|---|---|
| Corretto 8 (`1.8.0_502`) | SUCCESS | 233 passed | 3097/3097 | `source/target 1.8` | major 52 |
| Temurin 11 (`11.0.33.1`) | SUCCESS | 233 passed | 3097/3097 | `--release 8` | major 52 |
| OpenJDK 17 (`17.0.2`) | SUCCESS | 233 passed | 3097/3097 | `--release 8` | major 52 |
| OpenJDK 21 (`21.0.2`) | SUCCESS | 233 passed | 3097/3097 | `--release 8` | major 52 |

On JDK 9 and later the `jdk9-plus` profile compiles with `--release 8`, which
also rejects calls to Java 9+ APIs. JDK 21 reports that targeting 8 is
obsolete; that message is suppressed with `-Xlint:-options` in the same
profile.

## 8. Druid comparison of the baseline package

The baseline package also contains a Druid reference (`DruidProbe.java`,
`druid.tsv`) that is not part of this repository; it was run from the original
package directory with Temurin 11 and the Druid 1.2.27 JAR from Maven Central
(downloaded to a temporary directory, SHA-256 checked by `verify.py`):

```
$ python3 verify.py /path/to/druid-1.2.27.jar
expected.jsonl 60 OK
60/60 query IDs independently checked
druid.tsv 60 OK
```

This only confirms that the reference data of the package reproduces. No
Druid value was used as a reference for the Java port, and no comparison of
Druid output with this library is claimed.

## 9. Not executed on this machine

- Production slow-log samples: none were available. The Flink comparison
  described in [FLINK_ROLLOUT.md](FLINK_ROLLOUT.md) has not been carried out.
