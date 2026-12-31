package com.github.cg831344.sqlfingerprint;

import java.util.Objects;

/**
 * Immutable result of one fingerprint computation: the normalized text and the
 * query ID derived from it.
 *
 * <p>{@link #toString()} deliberately omits the fingerprint text: the text can
 * retain literals and should not end up in logs by accident.</p>
 */
public final class Analysis {
    private final String fingerprint;
    private final String queryId;

    Analysis(String fingerprint, String queryId) {
        this.fingerprint = fingerprint;
        this.queryId = queryId;
    }

    /** Normalized query text. It may still contain literals; do not log it. */
    public String fingerprint() {
        return fingerprint;
    }

    /** 16 uppercase hex characters derived from {@link #fingerprint()}. */
    public String queryId() {
        return queryId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Analysis)) {
            return false;
        }
        Analysis other = (Analysis) o;
        return fingerprint.equals(other.fingerprint) && queryId.equals(other.queryId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(fingerprint, queryId);
    }

    @Override
    public String toString() {
        return "Analysis[fingerprintLength=" + fingerprint.length() + ", queryId=" + queryId + "]";
    }
}
