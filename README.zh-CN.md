# sql-fingerprint-java

面向 Java 8+ 的 SQL 指纹与 Query ID 库，移植自 Percona 的 Go 实现，并提供显式选择的 StarRocks 扩展。

- **兼容核心**：逐状态移植 [`github.com/percona/go-mysql/query`](https://github.com/percona/go-mysql/blob/2a02c0e647674249997e5bb34fd115db5ebde7df/query/query.go) 中的 `Fingerprint` 与 `Id`，固定提交 `2a02c0e647674249997e5bb34fd115db5ebde7df`。对合法 UTF-8 输入，指纹文本逐字节一致、Query ID 一致，包括上游的固有怪癖。
- **STARROCKS_V1**：可选扩展，保留 `->` / `->>` 箭头并归一化数组字面量的首元素。它不会改变兼容核心的任何行为。
- Java 8 兼容、零运行时依赖、无状态、线程安全。

本项目未获得 Percona 背书。来源与许可见 [NOTICE](NOTICE) 与 [LICENSE](LICENSE)。

## 环境要求

运行时 Java 8 及以上。测试需要 JUnit 5 与 Gson（仅 test scope）。Go 差分测试另需 Go 1.25.x，未安装 Go 时会显式跳过（不会显示为通过）。

## 依赖

Maven 坐标（库发布到仓库后）：

```xml
<dependency>
  <groupId>com.github.cg831344</groupId>
  <artifactId>sql-fingerprint-java</artifactId>
  <version>0.1.0</version>
</dependency>
```

通过 JitPack（需要存在标签 `v0.1.0`）：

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

## 使用

```java
import com.github.cg831344.sqlfingerprint.PerconaFingerprint;
import com.github.cg831344.sqlfingerprint.starrocks.StarRocksFingerprint;

// Percona 兼容：与 Go 实现文本、ID 一致
String fp = PerconaFingerprint.fingerprint("SELECT * FROM users WHERE id=1");
// "select * from users where id=?"

String id = PerconaFingerprint.id(fp);
// "CFBB5352F61B370B"

PerconaFingerprint.Analysis a = PerconaFingerprint.analyze("SELECT * FROM users WHERE id=1");
a.fingerprint(); // 只归一化一次，再求 ID
a.queryId();

// replaceNumbersInWords 是每次调用的参数，不共享状态
PerconaFingerprint.fingerprint("SELECT c FROM org235.t", true); // "select c from org?.t"

// StarRocks 扩展：必须显式选择
StarRocksFingerprint.Result r = StarRocksFingerprint.analyze("SELECT array_map(x -> x + 1, [1,2,3])");
r.algorithmId();       // "STARROCKS_V1"
r.fingerprint().get(); // "select array_map(x -> x + ?, [?,?,?])"
r.isReliable();        // 空输入、超长、明显未闭合时为 false
r.aggregationKey();    // "STARROCKS_V1:<id>"，不可靠时为空
```

聚合时请把 `PerconaFingerprint.ALGORITHM_ID`（或 `Result.algorithmId()`）与来源、方言、开关、库名一起放入聚合键，避免不同算法/版本的结果混在一起。

指纹文本仍可能残留字面量（例如表名、列名，兼容核心中数组首元素也会保留），不要把指纹文本或原始 SQL 写入日志。

## "兼容"的含义

兼容范围是刻意收窄的，完整列表见 [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md)。

- 输入是合法 Unicode 的 Java 字符串（不含未配对代理项），否则以 `IllegalArgumentException` 拒绝。
- 上游在某些输入上会 panic（例如紧凑列表 `a in(1)`）；移植在完全相同的情形抛出 `UpstreamPanicException`，绝不返回被截断的结果。
- 唯一兼容基准是固定版本的上游。未使用 pt-fingerprint、数据库原生 Digest 或 Druid 的预期值。
- 通过的是有限的样例集合；这不等于任意 SQL 都一致，也不是针对其他库的性能声明。

## 构建与测试

```bash
mvn clean verify

# Go 差分测试（可选，需要 Go 1.25.x）
mvn test -Dtest=GoDifferentialTest -Dsurefire.failIfNoSpecifiedTests=false \
    -Dsqlfingerprint.go=/path/to/go -Dsqlfingerprint.goroot=/path/to/goroot

# JMH 基准（独立模块）
mvn install -DskipTests && mvn -f benchmarks/pom.xml package
java -jar benchmarks/target/benchmarks.jar

# Flink 示例（独立模块）
mvn -f examples/flink/pom.xml package
```

验证基准（60 条 Go 实测结果、Go 探针与 `verify.py`）位于 `verification/percona-baseline/`：

```bash
cd verification/percona-baseline
go test -count=1 -v github.com/percona/go-mysql/query
python3 verify.py
```

## 文档

- [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md)：兼容范围、已验证输入、局限
- [docs/STARROCKS_V1.md](docs/STARROCKS_V1.md)：扩展规则与允许差异清单
- [docs/ALGORITHM_VERSIONS.md](docs/ALGORITHM_VERSIONS.md)：算法版本记录
- [docs/UPSTREAM_TEST_MAP.md](docs/UPSTREAM_TEST_MAP.md)：Go 测试名到 Java 测试方法的映射
- [docs/VERIFICATION.md](docs/VERIFICATION.md)：实测记录与复现命令
- [docs/FLINK_ROLLOUT.md](docs/FLINK_ROLLOUT.md)：Flink 影子计算与对比方法

## 许可证

BSD 3-Clause。指纹状态机移植自 Percona 的 BSD-3-Clause 代码，保留了上游版权声明与许可全文。见 [LICENSE](LICENSE) 与 [NOTICE](NOTICE)。
