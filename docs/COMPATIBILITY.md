# Compatibility scope

## Baseline

| Item | Value |
|---|---|
| Module | `github.com/percona/go-mysql` |
| Version | `v0.0.0-20260721111653-2a02c0e64767` |
| Commit | `2a02c0e647674249997e5bb34fd115db5ebde7df` |
| Source files | `query/query.go` (Fingerprint, Id), `query/query_test.go` |
| Port scope | the whole `Fingerprint` state machine, `Id`, `isSpace`, `wordIn`; the subquery recursion added in this revision |
| Not ported | the package-level mutable switches (`Debug`, `ReplaceNumbersInWords`) become per-call arguments; the `Debug` trace output is not ported |

`pt-fingerprint`, database-native digests and Druid were not used as references.

## V3 behavior

Both public APIs use the same scanner. The original Go data stays in
[expected.jsonl](../src/test/resources/baseline/expected.jsonl). V3 retains the V2 results for those 60 inputs.
`id(text)` still computes the last eight bytes of MD5 over UTF-8 as 16 uppercase
hex digits. Changing the text changes the grouping input.

| SQL fragment | V3 fingerprint | Reason |
|---|---|---|
| `id IN (WITH c AS (SELECT 1) SELECT * FROM c)` | `id in(with c as (select ?) select * from c)` | Preserve the CTE and its source tables. |
| `id IN (1,(SELECT k FROM t))` | `id in(?,(select k from t))` | A scalar query in any position preserves the list structure. |
| `id IN /* note */ (1,2)` | `id in(?+)` | Skip ordinary comments before the list. |
| `OVER(ORDER BY a ASC,b DESC)` | `over(order by a,b desc)` | Remove the default direction in each window. |
| `MAP{1:-2,3:4}, arr[2:5]` | `map{?:?,?:?}, arr[?:?]` | Normalize keys, values and slice bounds. |
| `[TRUE, NULL], struct(1, FALSE)` | `[?, ?], struct(?, ?)` | Normalize literal arguments and elements. Keep predicates such as `IS NULL` and `IS FALSE`. |
| `a IN(1)` and `a IN (1,2)` | `a in(?+)` | Output grows as needed, even for repeated single-item lists. |
| `a-b`, `a+b`, `b` | `a-b`, `a+b`, `b` | Keep the operands and operator. |
| `a=-12.25`, `1e+3`, `a+1` | `a=?`, `?`, `a+?` | Distinguish signed literals, exponents and addition. |
| `data->'name'`, `data > 'name'` | `data->?`, `data > ?` | Preserve arrows and existing spaces. |
| `[1,2,3]` and `[4,5,6]` | `[?,?,?]` | Normalize the first element too. |
| `a IN (1, /* ) */ 2)` | `a in(?+)` | Ignore parentheses in comments and quoted text. |
| `'a''b'` | `?` | Doubled quotes belong to one literal. |
| `SELECT Ⱥ, İ` | `select ⱥ, i` | Write the actual length after converting case. |

## Preserved behavior and limits

- `id=1`, `id = 1` and `id=1;` still yield `id=?`, `id = ?` and `id=?;`.
- Ordinary `IN` and `VALUES` lists still collapse across widths and row counts.
  A parenthesized expression starting with `SELECT` or `WITH` preserves the
  structure of the entire list, including other rows in a multi-row insert.
- JSON path strings and quoted keys in `map` and `named_struct` are treated
  as literals. Array length, CTE names and identifiers remain part of the
  fingerprint. Aliases and equivalent query rewrites can yield different IDs.
- `replaceNumbersInWords` remains a per-call option. The scanner uses the
  original Go Unicode lowercase table. Unpaired Java surrogates are rejected.
- `PerconaFingerprint` returns diagnostic text for incomplete SQL. Use
  `StarRocksFingerprint.analyze` and check `aggregationKey()` for grouping.
  Empty text, pure ordinary comments and whitespace yield `EMPTY_INPUT`.
  Unclosed IN or VALUES lists yield `UNTERMINATED_LIST`. More specific string,
  identifier and comment reasons take precedence inside a list.
- The subquery recursion limit is 128. Beyond it, the Java core throws
  `UpstreamPanicException` and StarRocks reports `UPSTREAM_PANIC`. The limit
  applies to recursive list subqueries, not to ordinary nested parentheses.
- A scanner cannot validate all SQL or detect truncation after a complete
  token. Keep the collector’s truncation flag. Fingerprints may contain
  sensitive names or literal text.

## Upgrade

Recompile clients that reference the algorithm constants because Java may
inline them. Separate old and new aggregation keys using the
[algorithm identifiers](ALGORITHM_VERSIONS.md), even when the query ID stays
the same.
