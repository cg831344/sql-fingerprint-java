# sql-fingerprint-java

面向 Java 8+ 的 SQL 指纹与 Query ID 库，源自 [Percona Go 实现](https://github.com/percona/go-mysql/blob/2a02c0e647674249997e5bb34fd115db5ebde7df/query/query.go)。无运行时依赖，线程安全。

- **PERCONA_JAVA_V2** 修复了紧凑列表、运算符、数组、引号和注释的处理错误，保持原有空格和分号规则。
- **STARROCKS_V2** 复用同一套指纹规则，额外提供输入长度限制、可靠性状态和聚合键。

本项目未获得 Percona 背书。来源与许可见 [NOTICE](NOTICE) 与 [LICENSE](LICENSE)。

## 环境要求

运行时 Java 8 及以上。测试需要 JUnit 5 与 Gson（仅 test scope）。Go 差分测试另需 Go 1.25.x，未安装 Go 时会显式跳过（不会显示为通过）。

## 依赖

在项目根目录运行 `mvn install` 后，可在本地引用开发版。

```xml
<dependency>
  <groupId>com.github.cg831344</groupId>
  <artifactId>sql-fingerprint-java</artifactId>
  <version>0.2.0-SNAPSHOT</version>
</dependency>
```

## 使用

```java
import com.github.cg831344.sqlfingerprint.Analysis;
import com.github.cg831344.sqlfingerprint.PerconaFingerprint;
import com.github.cg831344.sqlfingerprint.starrocks.StarRocksFingerprint;

// 计算指纹和 Query ID
String fp = PerconaFingerprint.fingerprint("SELECT * FROM users WHERE id=1");
// "select * from users where id=?"

String id = PerconaFingerprint.id(fp);
// "CFBB5352F61B370B"

Analysis a = PerconaFingerprint.analyze("SELECT * FROM users WHERE id=1");
a.fingerprint(); // 只归一化一次，再求 ID
a.queryId();

// replaceNumbersInWords 是每次调用的参数，不共享状态
PerconaFingerprint.fingerprint("SELECT c FROM org235.t", true); // "select c from org?.t"

// StarRocks 扩展：必须显式选择
StarRocksFingerprint.Result r = StarRocksFingerprint.analyze("SELECT array_map(x -> x + 1, [1,2,3])");
r.algorithmId();       // "STARROCKS_V2"
r.fingerprint().get(); // "select array_map(x -> x + ?, [?,?,?])"
r.isReliable();        // 空输入、超长、明显未闭合时为 false
r.aggregationKey();    // "STARROCKS_V2:<id>"，不可靠时为空
```

聚合时请把 `PerconaFingerprint.ALGORITHM_ID`（或 `Result.algorithmId()`）与来源、方言、开关、库名一起放入聚合键，避免不同算法/版本的结果混在一起。

指纹文本仍可能残留字面量（例如表名、列名），不要把指纹文本或原始 SQL 写入日志。

## 从 0.1.0 升级

`a IN(1)` 现在生成 `a in(?+)`。紧凑表达式 `a-b`、`a+b` 和 `b` 分开统计。相同指纹文本的 Query ID 算法保持不变，部分 SQL 的指纹会变化。

两个算法标识均已更新。请重新编译引用旧常量的调用方，按算法标识隔离新旧聚合键。完整规则见 [兼容性说明](docs/COMPATIBILITY.md)。

- Java 字符串包含未配对代理项时抛出 `IllegalArgumentException`。
- `IN` 或 `VALUES` 中的子查询嵌套超过 128 层时，基础入口抛出 `UpstreamPanicException`。StarRocks 入口返回不可靠结果，不提供聚合键。
- StarRocks 会标记空指纹和明显未闭合的输入。截断发生在完整词后时，仍需依赖日志采集端的标记。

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
- [docs/STARROCKS_V2.md](docs/STARROCKS_V2.md)：0.1.0 的历史规则
- [docs/ALGORITHM_VERSIONS.md](docs/ALGORITHM_VERSIONS.md)：算法版本记录
- [docs/UPSTREAM_TEST_MAP.md](docs/UPSTREAM_TEST_MAP.md)：Go 测试名到 Java 测试方法的映射
- [docs/VERIFICATION.md](docs/VERIFICATION.md)：实测记录与复现命令
- [docs/FLINK_ROLLOUT.md](docs/FLINK_ROLLOUT.md)：Flink 影子计算与对比方法

## 许可证

BSD 3-Clause。指纹状态机移植自 Percona 的 BSD-3-Clause 代码，保留了上游版权声明与许可全文。见 [LICENSE](LICENSE) 与 [NOTICE](NOTICE)。
