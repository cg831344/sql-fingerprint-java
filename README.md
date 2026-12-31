# sql-fingerprint-java

A thread-safe Java 8+ SQL fingerprint and query ID library derived from
[Percona Go](https://github.com/percona/go-mysql/blob/2a02c0e647674249997e5bb34fd115db5ebde7df/query/query.go).
No runtime dependencies.

- **PERCONA_JAVA_V2** corrects list, operator, array, quoting and comment handling while retaining the existing spacing and semicolon rules.
- **STARROCKS_V2** uses the same fingerprint rules and adds a length limit, reliability checks and an aggregation key.

Not endorsed by Percona. See [NOTICE](NOTICE) and [LICENSE](LICENSE).

## Requirements

Java 8 or later at runtime. The test suite needs JUnit 5 and Gson (test
scope only). The Go differential test additionally needs the Go toolchain
(1.25.x) and is skipped when Go is not installed.

## Dependency

Run `mvn install` in the project root to use this development version locally.

```xml
<dependency>
  <groupId>com.github.cg831344</groupId>
  <artifactId>sql-fingerprint-java</artifactId>
  <version>0.2.0-SNAPSHOT</version>
</dependency>
```

## Usage

```java
import com.github.cg831344.sqlfingerprint.Analysis;
import com.github.cg831344.sqlfingerprint.PerconaFingerprint;
import com.github.cg831344.sqlfingerprint.starrocks.StarRocksFingerprint;

// Compute the fingerprint and query ID
String fp = PerconaFingerprint.fingerprint("SELECT * FROM users WHERE id=1");
// "select * from users where id=?"

String id = PerconaFingerprint.id(fp);
// "CFBB5352F61B370B"

Analysis a = PerconaFingerprint.analyze("SELECT * FROM users WHERE id=1");
a.fingerprint(); // computed once, then hashed
a.queryId();

// ReplaceNumbersInWords is a per-call argument, never shared state
PerconaFingerprint.fingerprint("SELECT c FROM org235.t", true); // "select c from org?.t"

// StarRocks extension: must be selected explicitly
StarRocksFingerprint.Result r = StarRocksFingerprint.analyze("SELECT array_map(x -> x + 1, [1,2,3])");
r.algorithmId();      // "STARROCKS_V2"
r.fingerprint().get(); // "select array_map(x -> x + ?, [?,?,?])"
r.isReliable();        // false for empty, too long or obviously unterminated input
r.aggregationKey();    // "STARROCKS_V2:<id>" or empty when not reliable
```

Keep `PerconaFingerprint.ALGORITHM_ID` (or `Result.algorithmId()`) in any
aggregation key together with the source, dialect, switch and database, so
results of different algorithms and versions are never mixed.

Fingerprint text can still contain literals (for example table or column names). Do
not write it or the raw SQL to logs.

## Upgrading from 0.1.0

`a IN(1)` now produces `a in(?+)`. Compact `a-b`, `a+b` and `b` produce three distinct fingerprints. The ID calculation for identical text is unchanged, but some inputs produce different text.

Both algorithm identifiers changed. Recompile consumers that reference the old Java constants and partition keys by algorithm. See [compatibility notes](docs/COMPATIBILITY.md).

- Unpaired surrogates cause `IllegalArgumentException`.
- More than 128 levels of subqueries in lists cause `UpstreamPanicException`. The StarRocks API reports an unreliable result without a key.
- StarRocks flags empty fingerprints and obviously unclosed input. Keep the collector’s truncation flag for input cut after a complete token.

## Build and test

```bash
mvn clean verify

# Go differential test (optional, needs Go 1.25.x)
mvn test -Dtest=GoDifferentialTest -Dsurefire.failIfNoSpecifiedTests=false \
    -Dsqlfingerprint.go=/path/to/go -Dsqlfingerprint.goroot=/path/to/goroot

# JMH benchmarks (stand-alone module)
mvn install -DskipTests && mvn -f benchmarks/pom.xml package
java -jar benchmarks/target/benchmarks.jar

# Flink example (stand-alone module)
mvn -f examples/flink/pom.xml package
```

The verification baseline (60 recorded Go results, the Go probe and
`verify.py`) is in `verification/percona-baseline/`:

```bash
cd verification/percona-baseline
go test -count=1 -v github.com/percona/go-mysql/query
python3 verify.py
```

## Documentation

- [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md) – scope, verified inputs, limitations
- [docs/STARROCKS_V2.md](docs/STARROCKS_V2.md) – historical rules for 0.1.0
- [docs/ALGORITHM_VERSIONS.md](docs/ALGORITHM_VERSIONS.md) – algorithm version record
- [docs/UPSTREAM_TEST_MAP.md](docs/UPSTREAM_TEST_MAP.md) – Go test name to Java test method mapping
- [docs/VERIFICATION.md](docs/VERIFICATION.md) – recorded test results and how to reproduce them
- [docs/FLINK_ROLLOUT.md](docs/FLINK_ROLLOUT.md) – shadow computation and comparison method for the Flink job

## License

BSD 3-Clause. The fingerprint state machine is a port of Percona's
BSD-3-Clause code; the upstream copyright notice and license text are
retained. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
