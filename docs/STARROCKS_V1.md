# STARROCKS_V1 extension (0.1.0 archive)

For the current scanner and reliability rules, see [V2 compatibility](COMPATIBILITY.md).

`STARROCKS_V1` is an extension of `sql-fingerprint-java`, not a Percona
algorithm. It exists because two upstream behaviours are wrong for StarRocks
statements, as measured against the Go implementation. It must be selected
explicitly (`StarRocksFingerprint.analyze`) and it never changes
`PerconaFingerprint`.

## Rules

Both rules are switches inside the same state machine. They operate on the
original input, not on a finished Percona fingerprint (the information that
the arrow rule needs is already lost in the Percona fingerprint).

### Rule 1: keep `->` and `->>`

Upstream reads a `-` as the possible sign of a number; the following `>` then
starts a new copy range, which drops the dash. In `STARROCKS_V1` a `-` that is
directly followed by `>` is kept together with it, including the `->>`
variant.

| Input | Percona mode | STARROCKS_V1 |
|---|---|---|
| `SELECT data -> 'name' FROM users` | `select data > ? from users` | `select data -> ? from users` |
| `SELECT data > 'name' FROM users` | `select data > ? from users` | `select data > ? from users` |
| `SELECT data->'name' FROM users` | `select >? from users` | `select data->? from users` |
| `SELECT data ->> 'name' FROM users` | `select data >> ? from users` | `select data ->> ? from users` |
| `SELECT array_map(x -> x + 1, [1,2,3])` | `select array_map(x > x + ?, [1,?,?])` | `select array_map(x -> x + ?, [?,?,?])` |

The rule only fires in the part of the scanner that is reached outside strings,
backtick identifiers and comments, so it cannot match inside them:
`'a -> b'`, `` `a->b` ``, `-- a -> b`, `/* -> */` are untouched.

### Rule 2: normalize the first element of an array literal

Upstream starts a number only after `(` or `,`. The first element of
`[1,2,3]` follows `[`, so it was copied as a word. `STARROCKS_V1` treats `[`
like `(` and `,`.

| Input | Percona mode | STARROCKS_V1 |
|---|---|---|
| `SELECT [1,2,3]` | `select [1,?,?]` | `select [?,?,?]` |
| `SELECT [4,5,6]` | `select [4,?,?]` | `select [?,?,?]` |
| `SELECT [-1,-2]` | `select [?,?]` | `select [?,?]` |
| `SELECT [[1,2],[3,4]]` | `select [[1,?],[3,?]]` | `select [[?,?],[?,?]]` |
| `SELECT arr[1]` | `select arr[1]` | `select arr[?]` |
| `SELECT [1,a*b]` | `select [1,a*b]` | `select [?,a*b]` |

Negative numbers, nested arrays, array indexing and expressions are covered by
`StarRocksFingerprintTest`.

## What the extension deliberately does not change

Everything else follows the compatible core, including behaviours that are
questionable for StarRocks. They are listed here so that nobody assumes
otherwise; changing them would be a new rule that has not been agreed.

| Input | STARROCKS_V1 | Why |
|---|---|---|
| `select a-b from t` | `select b from t` | a compact binary `-` followed by an identifier loses its left operand upstream; the extension only recognises `-` when the next byte is `>` |
| `select a+b from t` | `select b from t` | same for `+` |
| `select 1->2 from t` | `select ?>? from t` | a `-` directly after a digit is part of the number upstream, so the arrow is not seen |
| `select a-->b` | `select >b` | `--` is handled as upstream does |
| `SELECT data -> 'name' FROM users` vs `SELECT data > 'name' FROM users` | different | fixed by rule 1 |
| `INSERT INTO t VALUES (1,2)` vs `VALUES (1,2,3)` | same | row width is not preserved upstream |
| `SELECT c FROM org235.t` | unchanged | digits inside words are kept unless `replaceNumbersInWords` is `true` |
| `/*+ hint */`, `/*! ... */`, spacing around operators, trailing `;` | as upstream | no new normalisation of hints, whitespace or identifiers |

## Permitted differences from the compatible core

The extension may differ from the Percona result only when one of the two
rules applies. `StarRocksDeviationAllowlistTest` runs all 60 baseline cases
through both algorithms and enforces this list; every listed case must
actually differ and no other case may differ.

```
arrow, arrowcompact, json, json2, lambda, lambda2, nested, simple-lambda,
simple-lambda-real, array1, array2, array-map, array-map2
```

The list is checked against the 60 baseline cases only. A statement that
contains an arrow or an array literal outside the baseline behaves the same
way, but it is not covered by this list.

## Result, status and reason

Every `StarRocksFingerprint.Result` carries its own algorithm identifier
(`STARROCKS_V1`) and a status. The query ID uses the same digest function as
`PerconaFingerprint.id` but is computed over the extension fingerprint, so it
is a different number and must be stored with the algorithm identifier.

| Status | Reason | Meaning |
|---|---|---|
| `OK` | `NONE` | fingerprint computed, nothing obviously unclosed |
| `UNRELIABLE` | `EMPTY_INPUT` | the input is empty |
| `UNRELIABLE` | `INPUT_TOO_LONG` | the input is longer than `maxInputChars`; nothing was computed |
| `UNRELIABLE` | `UNTERMINATED_STRING` | a `'` or `"` string literal is not closed |
| `UNRELIABLE` | `UNTERMINATED_IDENTIFIER` | a backtick identifier is not closed |
| `UNRELIABLE` | `UNTERMINATED_COMMENT` | a `/*` comment is not closed |
| `UNRELIABLE` | `UPSTREAM_PANIC` | the upstream scanner cannot process the input (see `UpstreamPanicException`) |

`aggregationKey()` is empty unless the status is `OK`. Callers must not use
an unreliable result as a normal aggregation key. The fingerprint text is
still reported for unreliable inputs other than `INPUT_TOO_LONG` and
`UPSTREAM_PANIC`, because it is deterministic and useful for diagnostics.

The check is a scan, not a parser. A statement cut off after a complete token
(`SELECT * FROM t WHERE a=1 AND b`) still has status `OK`; truncation must
also be flagged by the log collector, as described in
[FLINK_ROLLOUT.md](FLINK_ROLLOUT.md).

## Fingerprint text and logging

Fingerprint text can still contain literals: identifiers, the values of
strings inside executable comments, and anything upstream does not replace.
Do not write the fingerprint text, the raw SQL or business values to logs or
exception messages. `toString()` of the result shows lengths and the query ID
only.
