package com.github.cg831344.sqlfingerprint.examples.flink;

import java.io.Serializable;

import com.github.cg831344.sqlfingerprint.Analysis;
import com.github.cg831344.sqlfingerprint.starrocks.StarRocksFingerprint;

/**
 * A slow-log event enriched with the legacy hash and the two shadow results.
 * The downstream sink decides which key to aggregate on; nothing here switches
 * the production grouping.
 */
public class EnrichedEvent implements Serializable {
    private static final long serialVersionUID = 1L;

    private SlowLogEvent event;
    /** The hash the pipeline uses today. */
    private String legacySqlHash;
    private Analysis percona;
    private StarRocksFingerprint.Result starRocks;
    /** Key for the Percona grouping: source|dialect|algorithm|switch|db|queryId */
    private String perconaKey;
    /** Key for the STARROCKS_V3 grouping, or null when the result is unreliable. */
    private String starRocksKey;
    /** Why neither result may be used as a normal aggregation key, or null. */
    private String unusableReason;

    public SlowLogEvent getEvent() {
        return event;
    }

    public void setEvent(SlowLogEvent event) {
        this.event = event;
    }

    public String getLegacySqlHash() {
        return legacySqlHash;
    }

    public void setLegacySqlHash(String legacySqlHash) {
        this.legacySqlHash = legacySqlHash;
    }

    public Analysis getPercona() {
        return percona;
    }

    public void setPercona(Analysis percona) {
        this.percona = percona;
    }

    public StarRocksFingerprint.Result getStarRocks() {
        return starRocks;
    }

    public void setStarRocks(StarRocksFingerprint.Result starRocks) {
        this.starRocks = starRocks;
    }

    public String getPerconaKey() {
        return perconaKey;
    }

    public void setPerconaKey(String perconaKey) {
        this.perconaKey = perconaKey;
    }

    public String getStarRocksKey() {
        return starRocksKey;
    }

    public void setStarRocksKey(String starRocksKey) {
        this.starRocksKey = starRocksKey;
    }

    public String getUnusableReason() {
        return unusableReason;
    }

    public void setUnusableReason(String unusableReason) {
        this.unusableReason = unusableReason;
    }

    @Override
    public String toString() {
        // Never include SQL or fingerprint text: both can contain literals.
        return "EnrichedEvent[perconaKey=" + perconaKey + ", starRocksKey=" + starRocksKey + ", unusableReason="
                + unusableReason + "]";
    }
}
