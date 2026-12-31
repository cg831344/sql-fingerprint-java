# sql-fingerprint-java

SQL fingerprint and query ID for Java 8+, ported from the Percona Go
implementation, with an explicit StarRocks extension.

- **Compatible core**: a statement-by-state port of `Fingerprint` and `Id` in
  [`github.com/percona/go-mysql/query`](https://github.com/percona/go-mysql/blob/2a02c0e647674249997e5bb34fd115db5ebde7df/query/query.go),
  pinned to commit `2a02c0e647674249997e5bb34fd115db5ebde7df`. For valid UTF-8
  input it produces byte-for-byte the same fingerprint text and the same
  query ID as the Go code, including the upstream quirks.
- **STARROCKS_V1**: an opt-in extension that keeps `->` / `->>` arrows and
  normalizes the first element of array literals. It never changes the
  compatible core.
- Java 8 compatible, no runtime dependencies, stateless and thread-safe.

Not endorsed by Percona. See [NOTICE](NOTICE) and [LICENSE](LICENSE).

## Requirements

Java 8 or later at runtime. The test suite needs JUnit 5 and Gson (test
scope only). The Go differential test additionally needs the Go toolchain
(1.25.x) and is skipped when Go is not installed.

## Dependency

Maven coordinates (after the library is available from a repository):

```xml
<dependency>
  <groupId>com.github.cg831344</groupId>
  <artifactId>sql-fingerprint-java</artifactId>
  <version>0.1.0</version>
</dependency>
```

Via JitPack, once a tag `v0.1.0` exists:

```xml
<repositories>
  <repository>
    <id>jitpack.io</id>
    <url>https://jitpack.io</url>
  </repository>
</repositories>

<dependency>
  <groupId>com.github.cg831344</groupId>
  <artifactId>sql-fingerprint-java</artifactId>
  <version>v0.1.0</version>
</dependency>
```

## Usage

```java
import com.github.cg831344.sqlfingerprint.PerconaFingerprint;
import com.github.cg831344.sqlfingerprint.starrocks.StarRocksFingerprint;

// Percona-compatible: same text and same ID as the Go implementation
String fp = PerconaFingerprint.fingerprint("SELECT * FROM users WHERE id=1");
// "select * from users where id=?"

String id = PerconaFingerprint.id(fp);
// "CFBB5352F61B370B"

PerconaFingerprint.Analysis a = PerconaFingerprint.analyze("SELECT * FROM users WHERE id=1");
a.fingerprint(); // computed once, then hashed
a.queryId();

// ReplaceNumbersInWords is a per-call argument, never shared state
PerconaFingerprint.fingerprint("SELECT c FROM org235.t", true); // "select c from org?.t"

// StarRocks extension: must be selected explicitly
StarRocksFingerprint.Result r = StarRocksFingerprint.analyze("SELECT array_map(x -> x + 1, [1,2,3])");
r.algorithmId();      // "STARROCKS_V1"
r.fingerprint().get(); // "select array_map(x -> x + ?, [?,?,?])"
r.isReliable();        // false for empty, too long or obviously unterminated input
r.aggregationKey();    // "STARROCKS_V1:<id>" or empty when not reliable
```

Keep `PerconaFingerprint.ALGORITHM_ID` (or `Result.algorithmId()`) in any
aggregation key together with the source, dialect, switch and database, so
results of different algorithms and versions are never mixed.

Fingerprint text can still contain literals (for example table or column
names, and the first element of an array literal in the compatible core). Do
not write it or the raw SQL to logs.

## What "compatible" means

The scope is deliberate and narrow; see [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md)
for the full list.

- Inputs are Java strings that are valid Unicode (no unpaired surrogates).
  Anything else is rejected with `IllegalArgumentException`.
- Upstream fails with a panic on some inputs (for example the compact list
  `a in(1)`); the port throws `UpstreamPanicException` in exactly the same
  cases and never returns a truncated result.
- The pinned upstream is the only compatibility baseline. pt-fingerprint,
  database-native digests and Druid were not used as references.
- A finite set of cases is verified; this is not a claim that every
  possible SQL statement behaves identically, nor a performance claim
  against other libraries.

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
- [docs/STARROCKS_V1.md](docs/STARROCKS_V1.md) – extension rules and the list of permitted differences
- [docs/ALGORITHM_VERSIONS.md](docs/ALGORITHM_VERSIONS.md) – algorithm version record
- [docs/UPSTREAM_TEST_MAP.md](docs/UPSTREAM_TEST_MAP.md) – Go test name to Java test method mapping
- [docs/VERIFICATION.md](docs/VERIFICATION.md) – recorded test results and how to reproduce them
- [docs/FLINK_ROLLOUT.md](docs/FLINK_ROLLOUT.md) – shadow computation and comparison method for the Flink job

## License

BSD 3-Clause. The fingerprint state machine is a port of Percona's
BSD-3-Clause code; the upstream copyright notice and license text are
retained. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
