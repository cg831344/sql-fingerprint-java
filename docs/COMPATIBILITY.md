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

## What is promised

For a Java `String` that is valid Unicode (no unpaired surrogates):

1. `PerconaFingerprint.fingerprint(sql, replaceNumbersInWords)` returns exactly the bytes that `query.Fingerprint(sql)` returns for the same switch setting.
2. `PerconaFingerprint.id(fingerprint)` returns exactly `query.Id(fingerprint)`: MD5 of the UTF-8 bytes, last 8 bytes, 16 uppercase hex characters.
3. If `query.Fingerprint` panics for an input, the port throws `UpstreamPanicException` for the same input, and vice versa.

Verified on: the 60 recorded baseline cases, every assertion of the upstream test file (18 functions, 45 named sub-tests), and a seeded differential corpus of 3000 generated inputs plus explicit edge cases (see [VERIFICATION.md](VERIFICATION.md)). This is a finite set; it is not a proof for arbitrary SQL.

## Inputs that are rejected

| Input | Behaviour | Reason |
|---|---|---|
| `null` | `NullPointerException` | documented Java convention |
| String with an unpaired surrogate (`"\uD800"`, `"a\uDC00"`) | `IllegalArgumentException` | Go works on bytes and would accept anything; a lone surrogate has no UTF-8 form, so encoding it would invent bytes the Go code never saw |

Everything else is processed, including empty strings, NUL characters, control characters and text of any length.

## Upstream behaviour that is reproduced on purpose

The port does not "fix" the upstream algorithm. The following behaviours are part of the compatibility promise and are covered by tests.

| Input (Percona mode) | Output | Note |
|---|---|---|
| `SELECT * FROM users WHERE id=1` vs `id = 1` | `select * from users where id=?` vs `select * from users where id = ?` | spacing around operators is kept, so they are different fingerprints |
| `SELECT * FROM t WHERE id=2;` | `select * from t where id=?;` | the trailing semicolon is kept |
| `INSERT INTO t VALUES (1,2)` and `VALUES (1,2,3)` | `insert into t values(?+)` | the number of columns per row is not preserved |
| `SELECT data -> 'name'` and `SELECT data > 'name'` | `select data > ?` | the dash of `->` is dropped, so the arrow and a comparison collide |
| `SELECT data->'name' FROM users` | `select >? from users` | compact form loses the identifier too |
| `SELECT [1,2,3]` vs `SELECT [4,5,6]` | `select [1,?,?]` vs `select [4,?,?]` | the first array element is not normalized |
| `select a-b from t`, `select a+b from t`, `select b from t` | `select b from t` | a compact binary `+`/`-` followed by an identifier loses the left operand |
| `score=-12.25` | `score=?` | a sign directly before a number is part of the number |
| `USE db01` | `use ?` | first word `use` |
| `CALL proc(1,2)` | `call proc` | arguments removed, name case kept |
| `SELECT /*+ hint */ * FROM t` | `select * from t` | optimizer hints removed |
| `SELECT /*! SQL_NO_CACHE */ * FROM t` | `select /*! sql_no_cache */ * from t` | MySQL-specific code kept and lowercased |
| `ORDER BY a ASC` | `order by a` | `ASC` removed, `DESC` kept |
| `b = NULL` | `b = ?` | `NULL` after an operator becomes `?`; `IS NULL` is kept |
| `SELECT * FROM t WHERE a='unfinished` | `select * from t where a=` | an unterminated string returns a truncated fingerprint and a normal ID |
| `select a in(1)` | panic / `UpstreamPanicException` | the compact list makes the output one byte longer than the upstream buffer |

The StarRocks extension changes only the arrow and the first array element; see [STARROCKS_V1.md](STARROCKS_V1.md).

## Thread safety and state

The Go package has two package-level switches. In the port the switch is a
method argument; there is no mutable shared state, so calls from multiple
threads cannot influence each other.

## Byte-level details

The Go code scans the query by byte offset and decodes one UTF-8 rune at a
time. The port does the same on a `byte[]` so that every offset behaves like
the Go offset:

- Lower-casing follows Go's `unicode.ToLower` (Unicode 15.0.0 as shipped in Go 1.25). The mapping table is generated from Go (`tools/gen-lowercase`) instead of using `Character.toLowerCase`, so the result does not depend on the Unicode version of the JDK.
- `strings.TrimSpace` uses the Unicode `White_Space` property (25 code points), not `String.trim()`.
- The output buffer has the same size as in Go; writes are bounds-checked the way Go's slice operations are.

## Not claimed

- Behaviour for any other upstream version.
- Equivalence with pt-fingerprint, a database digest or Druid.
- That the fingerprint is "good" for grouping. It is the upstream fingerprint, with its known collisions and splits (see the table above).
- Any performance ranking against other libraries.
