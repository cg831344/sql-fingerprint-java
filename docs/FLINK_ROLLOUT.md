# Flink rollout: shadow computation and comparison

This document describes how to introduce the fingerprints into the Flink job
without changing what is in production. **Nothing here has been validated on
production logs.** No production slow-log sample was available when the
library was written, so the comparison below is a method, not a result. The
job must not switch its aggregation keys until the comparison has been run
on real data and reviewed.

## 1. Shadow computation

`examples/flink/SqlFingerprintFunction` shows the shape:

- keep the legacy `sql_hash` exactly as it is produced today;
- compute, next to it, `PerconaFingerprint.analyze(sql)` (`percona_query_id`)
  and `StarRocksFingerprint.analyze(sql)`;
- build aggregation keys that are isolated by source, dialect, algorithm
  identifier, switch and database:

  ```
  source | dialect | algorithm | replaceNumbersInWords | database | queryId
  ```

- events that must not become normal aggregation keys are emitted without a
  key and counted (`sqlFingerprintUnusable`):
  - the collector flagged the line as truncated or too long;
  - the input is empty;
  - the library cannot process the input (`UpstreamPanicException`, text that
    is not valid Unicode);
  - `STARROCKS_V1` reports `UNTERMINATED_STRING`, `UNTERMINATED_IDENTIFIER`,
    `UNTERMINATED_COMMENT` or `INPUT_TOO_LONG`.

The collector's truncation flag is required: the scan inside the library only
sees unclosed strings, identifiers and comments. A statement cut off after a
complete token is not detected.

## 2. What to compare

Keep the three things apart; they answer different questions.

| Dimension | Question |
|---|---|
| Fingerprint text | is the normalized text what you expect for this statement family? Inspect samples by hand. |
| Query ID | which statements are grouped together? This is what the aggregation uses. |
| Grouping dimensions | are results from different sources, dialects, databases or algorithms kept apart? |

Suggested checks, each computed on the same time window from both the legacy
hash and the new IDs:

1. **Old groups that split.** For each legacy `sql_hash` group, count the
   distinct `percona_query_id` values. A split is expected when the legacy
   hash ignores something the new fingerprint keeps (for example operator
   spacing) or when the legacy hash folds things that are really different
   statements. Review the largest split groups by hand.
2. **New groups that merge.** For each `percona_query_id` group, count the
   distinct legacy hashes and the number of distinct raw statements. A merge is
   expected for literal values. Look at groups that merge statements with
   different table names, column names or statement types: those are
   upstream collisions (see the table in [COMPATIBILITY.md](COMPATIBILITY.md))
   and are the reason the STARROCKS_V1 result is computed next to it.
3. **Failure samples.** Count events per `unusableReason` and compare with the
   total. A high number of `FLAGGED_TRUNCATED` means the collector cuts
   statements before the fingerprint sees them; `UPSTREAM_PANIC` means
   compact value lists are common in this workload.
4. **Top SQL by CPU.** Rank groups by `SUM(cpuMs)` for the legacy hash, the
   Percona ID and the STARROCKS_V1 ID. The ranking by total CPU is more
   stable than the ranking by count, because a merge moves the sum of its
   members. Compare the top 20 of each ranking: statements that move up or
   down a lot are the ones to inspect.

"Did not throw" is not a correctness check; every row of the comparison has
to be looked at as a grouping decision.

## 3. Suggested query sketch

```sql
-- old groups that split
SELECT legacy_sql_hash, COUNT(DISTINCT percona_query_id) AS ids, COUNT(*) AS n
FROM enriched_events
WHERE percona_key IS NOT NULL
GROUP BY legacy_sql_hash
HAVING ids > 1
ORDER BY n DESC
LIMIT 50;

-- new groups that merge statements with different text
SELECT percona_query_id, COUNT(DISTINCT legacy_sql_hash) AS hashes, COUNT(*) AS n,
       SUM(cpu_ms) AS cpu_ms
FROM enriched_events
WHERE percona_key IS NOT NULL
GROUP BY percona_query_id
HAVING hashes > 1
ORDER BY cpu_ms DESC
LIMIT 50;

-- unusable events by reason
SELECT unusable_reason, COUNT(*) FROM enriched_events
WHERE unusable_reason IS NOT NULL
GROUP BY unusable_reason;
```

## 4. Rollout order

1. Deploy the shadow computation only. Aggregation still uses `sql_hash`.
2. Run the comparison on a representative window (at least one full day, so
   batch jobs and periodic queries are included).
3. Review the samples from steps 1, 2 and 4. Decide whether the Percona ID or
   the STARROCKS_V1 ID is the better grouping for this workload; they can
   differ, and that is expected.
4. Only then change the aggregation key, in a new table or with a new key
   column, keeping the old one for rollback.

## 5. Operational notes

- Fingerprint text may contain literals; store it only where the raw SQL is
  already stored, and never log it.
- MD5 is used because the upstream IDs use it. The IDs are for grouping, not
  for anything security related.
- The library has no shared state; the function is safe to use with any
  parallelism.
