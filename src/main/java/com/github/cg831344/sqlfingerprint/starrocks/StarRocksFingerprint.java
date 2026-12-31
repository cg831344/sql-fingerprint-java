package com.github.cg831344.sqlfingerprint.starrocks;

import java.util.Objects;
import java.util.Optional;

import com.github.cg831344.sqlfingerprint.PerconaFingerprint;
import com.github.cg831344.sqlfingerprint.UpstreamPanicException;
import com.github.cg831344.sqlfingerprint.internal.GoQueryFingerprint;
import com.github.cg831344.sqlfingerprint.internal.Utf8;

/**
 * Uses the same V3 scanner and query ID calculation as {@link PerconaFingerprint}.
 * The result also reports whether the fingerprint can be used for grouping.
 * An empty fingerprint or an unclosed string, identifier, comment or value
 * list is unreliable. This scan cannot detect every form of truncated SQL.
 */
public final class StarRocksFingerprint {
    /** Identifier of this extension. Change it whenever a rule changes. */
    public static final String ALGORITHM_ID = "STARROCKS_V3";

    /** Whether the result may be used as an aggregation key. */
    public enum Status {
        /** Fingerprint computed and no obviously unclosed construct was found. */
        OK,
        /** Input is empty, too long, unterminated, or nested too deeply. */
        UNRELIABLE
    }

    /** Why a result is {@link Status#UNRELIABLE}. */
    public enum Reason {
        NONE,
        /** The input is empty or contains no fingerprintable text. */
        EMPTY_INPUT,
        /** The input is longer than the configured maximum. */
        INPUT_TOO_LONG,
        /** A string literal is not closed. */
        UNTERMINATED_STRING,
        /** A backtick-quoted identifier is not closed. */
        UNTERMINATED_IDENTIFIER,
        /** A block comment is not closed. */
        UNTERMINATED_COMMENT,
        /** Subquery nesting exceeds the scanner limit (see {@link UpstreamPanicException}). */
        UPSTREAM_PANIC,
        /** An IN or VALUES list is not closed. */
        UNTERMINATED_LIST
    }

    private StarRocksFingerprint() {
    }

    /** Analyzes {@code sql} with {@code replaceNumbersInWords = false} and no length limit. */
    public static Result analyze(String sql) {
        return analyze(sql, false, 0);
    }

    /** Analyzes {@code sql} with no length limit. */
    public static Result analyze(String sql, boolean replaceNumbersInWords) {
        return analyze(sql, replaceNumbersInWords, 0);
    }

    /**
     * Analyzes {@code sql}.
     *
     * @param replaceNumbersInWords
     *            also replace digits inside words, as in
     *            {@link PerconaFingerprint#fingerprint(String, boolean)}
     * @param maxInputChars
     *            inputs longer than this many UTF-16 code units are reported
     *            as {@link Reason#INPUT_TOO_LONG} and not fingerprinted;
     *            {@code 0} or less disables the limit
     * @throws NullPointerException if {@code sql} is null
     * @throws IllegalArgumentException if {@code sql} contains unpaired
     *         surrogates
     */
    public static Result analyze(String sql, boolean replaceNumbersInWords, int maxInputChars) {
        Objects.requireNonNull(sql, "sql");
        if (sql.isEmpty()) {
            return unreliable(Reason.EMPTY_INPUT, "");
        }
        if (maxInputChars > 0 && sql.length() > maxInputChars) {
            return unreliable(Reason.INPUT_TOO_LONG, null);
        }
        byte[] input = Utf8.encode(sql);
        GoQueryFingerprint engine = new GoQueryFingerprint();
        String fingerprint;
        try {
            fingerprint = engine.fingerprint(input, replaceNumbersInWords);
        } catch (UpstreamPanicException e) {
            return unreliable(Reason.UPSTREAM_PANIC, null);
        }
        Reason reason = unclosedReason(engine.finalState);
        if (reason == Reason.NONE && fingerprint.isEmpty()) {
            reason = Reason.EMPTY_INPUT;
        }
        String queryId = PerconaFingerprint.id(fingerprint);
        if (reason != Reason.NONE) {
            return new Result(Status.UNRELIABLE, reason, fingerprint, queryId);
        }
        return new Result(Status.OK, Reason.NONE, fingerprint, queryId);
    }

    private static Reason unclosedReason(byte finalState) {
        switch (finalState) {
        case GoQueryFingerprint.inValues:
            return Reason.UNTERMINATED_LIST;
        case GoQueryFingerprint.inQuote:
            return Reason.UNTERMINATED_STRING;
        case GoQueryFingerprint.inBackticks:
            return Reason.UNTERMINATED_IDENTIFIER;
        case GoQueryFingerprint.inMLC:
            return Reason.UNTERMINATED_COMMENT;
        default:
            return Reason.NONE;
        }
    }

    private static Result unreliable(Reason reason, String fingerprint) {
        return new Result(Status.UNRELIABLE, reason, fingerprint, fingerprint == null ? null
                : PerconaFingerprint.id(fingerprint));
    }

    /** Immutable outcome of one {@link StarRocksFingerprint} computation. */
    public static final class Result {
        private final Status status;
        private final Reason reason;
        private final String fingerprint;
        private final String queryId;

        Result(Status status, Reason reason, String fingerprint, String queryId) {
            this.status = status;
            this.reason = reason;
            this.fingerprint = fingerprint;
            this.queryId = queryId;
        }

        /** Always {@link #ALGORITHM_ID}. */
        public String algorithmId() {
            return ALGORITHM_ID;
        }

        public Status status() {
            return status;
        }

        public Reason reason() {
            return reason;
        }

        /** {@code true} when {@link #status()} is {@link Status#OK}. */
        public boolean isReliable() {
            return status == Status.OK;
        }

        /**
         * The fingerprint text, or empty when it was not computed. It may
         * still contain literals; do not log it.
         */
        public Optional<String> fingerprint() {
            return Optional.ofNullable(fingerprint);
        }

        /** The query ID of the fingerprint, or empty when it was not computed. */
        public Optional<String> queryId() {
            return Optional.ofNullable(queryId);
        }

        /**
         * {@code STARROCKS_V3:<queryId>}, or empty when the result is not
         * {@link Status#OK}.
         */
        public Optional<String> aggregationKey() {
            if (!isReliable()) {
                return Optional.empty();
            }
            return Optional.of(ALGORITHM_ID + ":" + queryId);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Result)) {
                return false;
            }
            Result other = (Result) o;
            return status == other.status && reason == other.reason && Objects.equals(fingerprint, other.fingerprint)
                    && Objects.equals(queryId, other.queryId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(status, reason, fingerprint, queryId);
        }

        @Override
        public String toString() {
            return "StarRocksResult[algorithmId=" + ALGORITHM_ID + ", status=" + status + ", reason=" + reason
                    + ", fingerprintLength=" + (fingerprint == null ? -1 : fingerprint.length()) + ", queryId="
                    + queryId + "]";
        }
    }
}
