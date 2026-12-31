# Verification record

## 0.2.0-SNAPSHOT · V3 · 2026-12-31

Offline `mvn -o clean verify` passed on Corretto 8, Temurin 11, OpenJDK 17
and OpenJDK 21 with Maven 3.9.16 and Go 1.25.12 on macOS arm64. Each run
completed 314 tests with no failures, errors or skips.

- [ModernSqlTest](../src/test/java/com/github/cg831344/sqlfingerprint/ModernSqlTest.java)
  adds 45 tests. The grouping cases compare a query with a same-template
  variant and a structurally different query through both APIs. The other
  cases check exact text, options, the recursion limit and unreliable input.
- Coverage includes nested and recursive CTEs, window functions and
  `QUALIFY`, grouping sets, cube, rollup, JSON, arrays, maps, structs,
  lambdas, `UNNEST`, lateral joins and `INSERT INTO ... WITH ... SELECT`.
  These checks exercise the fingerprint scanner without running a database.
- All 60 fixed samples retain their V2 results. Of 3,097 comparisons,
  1,232 match Go exactly. The [V3 snapshot](../verification/differential/java-v3-differences.tsv)
  records 13 fixed, 15 edge and 1,837 generated differences, including 19 Go
  panics. Compared with V2, 53 of the 3,000 generated SQL inputs changed
  fingerprints. The corpus includes malformed input.
- A local robustness check on JDK 17 compared both APIs on 100,000 random
  token sequences and 30,000 generated inputs (seeds 20260101 through
  20260110). All returned matching text and IDs without exceptions.

## 0.2.0-SNAPSHOT · V2 · 2026-12-31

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
- The V2 difference snapshot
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

### Recheck the fixed Go baseline

Each row of [expected.jsonl](../src/test/resources/baseline/expected.jsonl)
contains the SQL, options and original Go result. From the repository root,
recompute the 60 results and compare them without overwriting the file.

```bash
cd verification/differential
baseline=../../src/test/resources/baseline/expected.jsonl
go run -mod=readonly probe_recover.go < "$baseline" | diff - "$baseline"
```
