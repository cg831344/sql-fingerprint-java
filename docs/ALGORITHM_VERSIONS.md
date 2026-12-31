# Algorithm version record

Every aggregation key that contains a query ID must also contain the algorithm
identifier below. A new row is added whenever the output for any input
changes; an existing row is never edited.

| Identifier | Library version | Upstream / rule set | Change | Date |
|---|---|---|---|---|
| `PERCONA_GO_MYSQL_QUERY_2A02C0E6` | 0.1.0 | `github.com/percona/go-mysql` `v0.0.0-20260721111653-2a02c0e64767`, commit `2a02c0e647674249997e5bb34fd115db5ebde7df`; `ReplaceNumbersInWords` is part of the key, not of the identifier | initial port of `Fingerprint` and `Id` | 2026-12-31 |
| `STARROCKS_V1` | 0.1.0 | Percona rules above plus: keep `->` / `->>`; `[` starts a number like `(` and `,` | initial extension | 2026-12-31 |
| `PERCONA_JAVA_V2` | 0.2.0-SNAPSHOT | same upstream, corrected Java scanner | operators, arrays, lists, literals, comments and UTF-8 output | 2026-12-31 |
| `STARROCKS_V2` | 0.2.0-SNAPSHOT | shared V2 scanner | same text and ID as the Java core, rejects empty fingerprints and unclosed lists for aggregation | 2026-12-31 |
| `PERCONA_JAVA_V3` | 0.2.0-SNAPSHOT | same upstream, corrected Java scanner | preserve CTEs and nested queries in lists, handle list comments, window ordering and collection literals | 2026-12-31 |
| `STARROCKS_V3` | 0.2.0-SNAPSHOT | shared V3 scanner | same text and ID as the Java core, detect unclosed lists even after intervening comments | 2026-12-31 |

The identifier is exposed as `PerconaFingerprint.ALGORITHM_ID` and
`StarRocksFingerprint.ALGORITHM_ID`.

## When a new identifier is needed

- A new upstream commit is adopted.
- A rule of the StarRocks extension changes, or a rule is added.
- The lower-case mapping table is regenerated from a Go version with a different Unicode version.

Refactors that do not change any output (verified by the baseline and
differential tests) keep the identifier.
