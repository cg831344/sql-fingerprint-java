package com.github.cg831344.sqlfingerprint.examples.flink;

import org.apache.flink.api.common.functions.RichFlatMapFunction;
import org.apache.flink.configuration.Configuration;
import org.apache.flink.metrics.Counter;
import org.apache.flink.util.Collector;

import com.github.cg831344.sqlfingerprint.Analysis;
import com.github.cg831344.sqlfingerprint.PerconaFingerprint;
import com.github.cg831344.sqlfingerprint.UpstreamPanicException;
import com.github.cg831344.sqlfingerprint.starrocks.StarRocksFingerprint;

/**
 * Shadow computation for a Flink job: keeps the legacy {@code sql_hash},
 * computes the Percona query ID and the STARROCKS_V1 result next to it, and
 * builds aggregation keys that are isolated by source, dialect, algorithm,
 * switch and database.
 *
 * <p>Events that the collector flagged as truncated or too long, inputs the
 * library cannot process, and inputs on which STARROCKS_V1 detects an
 * unclosed string, identifier or comment are emitted without any aggregation
 * key and counted in {@code sqlFingerprintUnusable}. They must not be added to
 * the normal aggregation tables. The detection is not a syntax check and does
 * not find every truncation.</p>
 *
 * <p>No SQL text, fingerprint text or business value is ever logged or put
 * into an exception message.</p>
 */
public class SqlFingerprintFunction extends RichFlatMapFunction<SlowLogEvent, EnrichedEvent> {
    private static final long serialVersionUID = 1L;

    private static final String SWITCH_PART = "replaceNumbersInWords=false";

    private final LegacySqlHash legacySqlHash;
    private final int maxInputChars;

    private transient Counter inputCount;
    private transient Counter flaggedTruncated;
    private transient Counter flaggedTooLong;
    private transient Counter rejectedInput;
    private transient Counter starRocksUnreliable;
    private transient Counter unusable;

    public SqlFingerprintFunction(LegacySqlHash legacySqlHash) {
        this(legacySqlHash, 0);
    }

    /**
     * @param legacySqlHash
     *            the hash currently used in production
     * @param maxInputChars
     *            inputs longer than this are reported as {@code INPUT_TOO_LONG}
     *            by {@link StarRocksFingerprint}; {@code <= 0} disables the limit
     */
    public SqlFingerprintFunction(LegacySqlHash legacySqlHash, int maxInputChars) {
        this.legacySqlHash = legacySqlHash;
        this.maxInputChars = maxInputChars;
    }

    @Override
    public void open(Configuration parameters) {
        inputCount = getRuntimeContext().getMetricGroup().counter("sqlFingerprintInputCount");
        flaggedTruncated = getRuntimeContext().getMetricGroup().counter("sqlFingerprintFlaggedTruncated");
        flaggedTooLong = getRuntimeContext().getMetricGroup().counter("sqlFingerprintFlaggedTooLong");
        rejectedInput = getRuntimeContext().getMetricGroup().counter("sqlFingerprintRejectedInput");
        starRocksUnreliable = getRuntimeContext().getMetricGroup().counter("sqlFingerprintStarRocksUnreliable");
        unusable = getRuntimeContext().getMetricGroup().counter("sqlFingerprintUnusable");
    }

    @Override
    public void flatMap(SlowLogEvent event, Collector<EnrichedEvent> out) {
        inputCount.inc();
        EnrichedEvent enriched = new EnrichedEvent();
        enriched.setEvent(event);
        String sql = event.getSql();

        // 1. Flags that came with the log line win over everything else.
        String reason = null;
        if (sql == null || sql.isEmpty()) {
            reason = "EMPTY_INPUT";
        } else if (event.isTruncated()) {
            flaggedTruncated.inc();
            reason = "FLAGGED_TRUNCATED";
        } else if (event.isTooLong()) {
            flaggedTooLong.inc();
            reason = "FLAGGED_TOO_LONG";
        }

        // 2. Shadow computation; the legacy hash is always produced for comparison.
        if (sql != null) {
            enriched.setLegacySqlHash(legacySqlHash.hash(sql));
        }
        boolean perconaOk = false;
        boolean inputRejected = false;
        if (sql != null) {
            try {
                Analysis percona = PerconaFingerprint.analyze(sql);
                enriched.setPercona(percona);
                perconaOk = true;
            } catch (UpstreamPanicException e) {
                rejectedInput.inc();
            } catch (IllegalArgumentException e) {
                // unpaired surrogates: the text has no UTF-8 form
                rejectedInput.inc();
                inputRejected = true;
            }
        }
        StarRocksFingerprint.Result starRocks = null;
        if (sql != null) {
            try {
                starRocks = StarRocksFingerprint.analyze(sql, false, maxInputChars);
                enriched.setStarRocks(starRocks);
                if (!starRocks.isReliable()) {
                    starRocksUnreliable.inc();
                }
            } catch (IllegalArgumentException e) {
                starRocksUnreliable.inc();
            }
        }

        // 3. Decide whether any key may be handed out.
        if (reason == null && !perconaOk) {
            reason = inputRejected ? "INPUT_NOT_UTF8" : "UPSTREAM_PANIC";
        }
        if (reason == null && (starRocks == null || !starRocks.isReliable())) {
            reason = "STARROCKS_" + (starRocks == null ? "REJECTED" : starRocks.reason());
        }
        if (reason == null) {
            enriched.setPerconaKey(key(event, PerconaFingerprint.ALGORITHM_ID, event.getDatabase(),
                    enriched.getPercona().queryId()));
            enriched.setStarRocksKey(key(event, StarRocksFingerprint.ALGORITHM_ID, event.getDatabase(),
                    starRocks.queryId().get()));
        } else {
            // The fingerprint text is still on the event for diagnostics, but
            // there is no key, so the event cannot be aggregated by mistake.
            enriched.setUnusableReason(reason);
            unusable.inc();
        }
        out.collect(enriched);
    }

    /** source|dialect|algorithm|switch|database|queryId */
    private static String key(SlowLogEvent event, String algorithm, String database, String queryId) {
        StringBuilder sb = new StringBuilder(96);
        sb.append(nvl(event.getSource())).append('|');
        sb.append(nvl(event.getDialect())).append('|');
        sb.append(algorithm).append('|');
        sb.append(SWITCH_PART).append('|');
        sb.append(nvl(database)).append('|');
        sb.append(queryId);
        return sb.toString();
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }
}
