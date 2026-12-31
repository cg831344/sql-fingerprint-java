# sql-fingerprint-java

A thread-safe Java 8+ SQL fingerprint and query ID library derived from
[Percona Go](https://github.com/percona/go-mysql/blob/2a02c0e647674249997e5bb34fd115db5ebde7df/query/query.go).
No runtime dependencies.

- **PERCONA_JAVA_V3** preserves CTEs and nested queries in lists and normalizes window ordering and collection literals. The existing spacing and semicolon rules still apply.
- **STARROCKS_V3** uses the same fingerprint rules and adds a length limit, reliability checks and an aggregation key.

Not endorsed by Percona. See [NOTICE](NOTICE) and [LICENSE](LICENSE).

## Requirements

Java 8 or later at runtime. The test suite needs JUnit 5 and Gson (test
scope only). The Go differential test additionally needs the Go toolchain
(1.25.x) and is skipped when Go is not installed.

## Dependency

Published through [JitPack](https://jitpack.io/#cg831344/sql-fingerprint-java).
Add the JitPack repository and the dependency:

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
  <version>v0.2.0</version>
  <!-- Use a pushed tag (e.g. v0.2.0), a commit hash, or main-SNAPSHOT. -->
</dependency>
```

Gradle:

```groovy
repositories {
    maven { url 'https://jitpack.io' }
}

dependencies {
    implementation 'com.github.cg831344:sql-fingerprint-java:v0.2.0'
}
```

JitPack builds on demand: after pushing a new tag or commit to GitHub, open
the [JitPack page](https://jitpack.io/#cg831344/sql-fingerprint-java) and
trigger a build for that version. The dependency resolves once the build is
green.

For local development, run `mvn install` in the project root and reference
`0.2.0-SNAPSHOT` instead.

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
r.algorithmId();      // "STARROCKS_V3"
r.fingerprint().get(); // "select array_map(x -> x + ?, [?,?,?])"
r.isReliable();        // false for empty, too long or obviously unterminated input
r.aggregationKey();    // "STARROCKS_V3:<id>" or empty when not reliable
```

Keep `PerconaFingerprint.ALGORITHM_ID` (or `Result.algorithmId()`) in any
aggregation key together with the source, dialect, switch and database, so
results of different algorithms and versions are never mixed.

Fingerprint text can still contain literals (for example table or column names). Do
not write it or the raw SQL to logs.

## Upgrading from V2

V3 separates `IN (WITH ... SELECT ...)` from `IN (1,2)` and groups window sorts with and without the default `ASC`. Query IDs change only where the fingerprint text changes. Recompile consumers of the Java constants and keep V2 and V3 aggregation keys separate. See [compatibility notes](docs/COMPATIBILITY.md).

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

## Documentation

- [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md) – scope, verified inputs, limitations
- [docs/ALGORITHM_VERSIONS.md](docs/ALGORITHM_VERSIONS.md) – algorithm version record
- [docs/VERIFICATION.md](docs/VERIFICATION.md) – recorded test results and how to reproduce them
- [docs/FLINK_ROLLOUT.md](docs/FLINK_ROLLOUT.md) – shadow computation and comparison method for the Flink job

## License

BSD 3-Clause. The fingerprint state machine is a port of Percona's
BSD-3-Clause code; the upstream copyright notice and license text are
retained. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
