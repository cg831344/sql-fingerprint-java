# Upstream test map

Mapping from `query_test.go` (pinned revision) to the Java tests. Each Go test
function is one Java test class; each Go assertion or sub-test is one Java
test method or one parameterized case.

| Go test function | Java class | Java cases | Count |
|---|---|---|---|
| `TestFingerprintBasic` (36 sub-tests) | `FingerprintBasicTest` | `fingerprint(name, query, expected)`, parameter `name` = Go sub-test name with spaces replaced by `_` | 36 |
| `TestFingerprintValueList` | `UpstreamAssertionTests` | `valueList_valuesList`, `valueList_valuesListMultipleRows`, `valueList_valueFunction`, `valueList_quotedValues` | 4 |
| `TestFingerprintInList` | `UpstreamAssertionTests` | `inList_strings`, `inList_stringsAndOtherConditions`, `inList_multipleListsAndOrderBy` | 3 |
| `TestFingerprintOrderBy` | `UpstreamAssertionTests` | `orderBy_removesAsc`, `orderBy_removesOnlyAsc`, `orderBy_removesAscFromSpacey` | 3 |
| `TestFingerprintOneLineComments` | `UpstreamAssertionTests` | `oneLineComments_removesComment`, `oneLineComments_removesCommentWithoutMushing`, `oneLineComments_multiLineCommentFollowedBySlash`, `oneLineComments_multiLineCommentImmediatelyFollowedBySlash`, `oneLineComments_eolComment`, `oneLineComments_hashComments` | 6 |
| `TestFingerprintTricky` | `UpstreamAssertionTests` | `tricky_hexLiteral`, `tricky_oneEqualsOne`, `tricky_caseWhenWithDates`, `tricky_valuesAfterOnDuplicateKey`, `tricky_onDuplicateKeyWithTab`, `tricky_informationSchemaQuery`, `tricky_emptyValueList`, `tricky_trailingCommentWithSlash`, `tricky_trailingComment` | 9 |
| `TestNumbersInFunctions` | `UpstreamAssertionTests` | `numbersInFunctions` | 1 |
| `TestId` | `UpstreamAssertionTests` | `id_helloWorld`, `id_longFingerprint`, `id_shortFingerprint` | 3 |
| `TestFingerprintPanicChallenge1` | `UpstreamAssertionTests` | `panicChallenge1_emptyStrings`, `panicChallenge1_emptyStringsFromTable` | 2 |
| `TestFingerprintPanicChallenge2` | `UpstreamAssertionTests` | `panicChallenge2_strings`, `panicChallenge2_stringsFromTable` | 2 |
| `TestFingerprintDashesInNames` | `UpstreamAssertionTests` | `dashesInNames_backtickIdentifiers`, `dashesInNames_leadingDashes`, `dashesInNames_benchmark` | 3 |
| `TestFingerprintKeywords` | `UpstreamAssertionTests` | `keywords_valueColumn` | 1 |
| `TestFingerprintUseIndex` | `UpstreamAssertionTests` | `useIndex` | 1 |
| `TestFingerprintWithNumberInDbName` (sets `ReplaceNumbersInWords = true`) | `UpstreamAssertionTests` | `numberInDbName_org`, `numberInDbName_createDatabase`, `numberInDbName_underscores`, `numberInDbName_rt5min`, `numberInDbName_prefixNotReplaced`, each calling `fingerprint(sql, true)` | 5 |
| `TestFingerprintMaxExecTimeWithBackticks` | `UpstreamAssertionTests` | `maxExecTime_withBackticks` | 1 |
| `TestFingerprintMaxExecTimeNoBackticks` | `UpstreamAssertionTests` | `maxExecTime_noBackticks` | 1 |
| `TestFingerprintSubqueries` (8 sub-tests) | `FingerprintSubqueriesTest` | `subqueries(name, query, expected)`, parameter `name` = Go sub-test name | 8 |
| `TestFingerprintSystemVariableQueries` (1 sub-test) | `FingerprintSubqueriesTest` | `systemVariableQueries(name, query, expected)` | 1 |

Totals: 18 Go test functions, 45 named sub-tests, 90 Java assertions.

## Tests that are not from upstream

| Java class | Purpose |
|---|---|
| `Baseline60Test` | the 60 recorded Go results plus 13 explicit V2 expectations (`cases.jsonl` / `expected.jsonl`), fingerprint compared as UTF-8 bytes and ID compared as text, aligned by name |
| `GoDifferentialTest` | seeded random corpus computed by Go (`verification/differential/probe_recover.go`) and by Java, compared case by case including panics |
| `ConcurrencyTest` | 8 threads, mixed switch settings, results must equal the single-threaded results |
| `ApiContractTest` | null handling, unpaired surrogates, compact list expansion, `analyze`, constants |
| `starrocks.StarRocksFingerprintTest` | extension rules and status reasons |
| `starrocks.StarRocksBaselineTest` | both APIs agree on text and ID across all 60 cases |
| `ScannerRegressionTest` | corrected scanner behavior, formatting, reliability and depth limits |
