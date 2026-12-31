package com.github.cg831344.sqlfingerprint;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;

import com.github.cg831344.sqlfingerprint.internal.GoQueryFingerprint;
import com.github.cg831344.sqlfingerprint.internal.Utf8;

/**
 * Java port of {@code Fingerprint} and {@code Id} from
 * {@code github.com/percona/go-mysql/query}, pinned to version
 * {@code v0.0.0-20260721111653-2a02c0e64767} (commit {@link #UPSTREAM_COMMIT}).
 *
 * <p>The implementation is a statement-by-state port of the upstream state
 * machine and does not add, remove or change any normalization rule. Inputs
 * that are valid UTF-8 produce byte-for-byte the same fingerprint text as the
 * Go code; the same inputs also produce the same failures (see
 * {@link UpstreamPanicException}).</p>
 *
 * <p>All methods are stateless and safe to call from multiple threads. Unlike
 * the Go package, the {@code ReplaceNumbersInWords} switch is a per-call
 * argument and is never shared between calls.</p>
 *
 * <p>Not endorsed by Percona. See NOTICE for attribution.</p>
 */
public final class PerconaFingerprint {
    /** Upstream module. */
    public static final String UPSTREAM_MODULE = "github.com/percona/go-mysql";

    /** Upstream pseudo-version the port follows. */
    public static final String UPSTREAM_VERSION = "v0.0.0-20260721111653-2a02c0e64767";

    /** Upstream commit the port follows. */
    public static final String UPSTREAM_COMMIT = "2a02c0e647674249997e5bb34fd115db5ebde7df";

    /** Upstream source files the port is derived from. */
    public static final String UPSTREAM_SOURCE = "query/query.go, query/query_test.go";

    /**
     * Stable identifier of this algorithm. Use it as part of any aggregation
     * key so results are never mixed with other algorithms or versions.
     */
    public static final String ALGORITHM_ID = "PERCONA_GO_MYSQL_QUERY_2A02C0E6";

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private PerconaFingerprint() {
    }

    /**
     * Equivalent of Go {@code query.Fingerprint(sql)} with
     * {@code ReplaceNumbersInWords = false}.
     *
     * @throws NullPointerException if {@code sql} is null
     * @throws IllegalArgumentException if {@code sql} contains unpaired
     *         surrogates and therefore has no UTF-8 form
     * @throws UpstreamPanicException if the upstream implementation would panic
     */
    public static String fingerprint(String sql) {
        return fingerprint(sql, false);
    }

    /**
     * Equivalent of Go {@code query.Fingerprint(sql)} with the given
     * {@code ReplaceNumbersInWords} setting. With {@code true}, digits inside
     * words are replaced too ({@code org235.t} becomes {@code org?.t}).
     */
    public static String fingerprint(String sql, boolean replaceNumbersInWords) {
        Objects.requireNonNull(sql, "sql");
        byte[] input = Utf8.encode(sql);
        return new GoQueryFingerprint().fingerprint(input, replaceNumbersInWords, GoQueryFingerprint.Rules.PERCONA);
    }

    /**
     * Equivalent of Go {@code query.Id(fingerprint)}: the last 8 bytes of the
     * MD5 of the UTF-8 encoding of {@code fingerprint}, as 16 uppercase hex
     * characters. Leading zeros are kept. The input is used as given; it is
     * not normalized again.
     *
     * <p>MD5 is used for compatibility with the upstream IDs. The value is only
     * suitable for grouping and counting queries.</p>
     *
     * @throws NullPointerException if {@code fingerprint} is null
     * @throws IllegalArgumentException if {@code fingerprint} contains unpaired
     *         surrogates
     */
    public static String id(String fingerprint) {
        Objects.requireNonNull(fingerprint, "fingerprint");
        byte[] digest = md5().digest(Utf8.encode(fingerprint));
        StringBuilder sb = new StringBuilder(16);
        for (int i = 8; i < 16; i++) {
            int b = digest[i] & 0xFF;
            sb.append(Character.toUpperCase(HEX[b >>> 4]));
            sb.append(Character.toUpperCase(HEX[b & 0x0F]));
        }
        return sb.toString();
    }

    /**
     * Fingerprint of {@code sql} together with its query ID, computed once.
     * Equivalent to {@code id(fingerprint(sql))}.
     */
    public static Analysis analyze(String sql) {
        return analyze(sql, false);
    }

    /** Fingerprint of {@code sql} together with its query ID, computed once. */
    public static Analysis analyze(String sql, boolean replaceNumbersInWords) {
        String fingerprint = fingerprint(sql, replaceNumbersInWords);
        return new Analysis(fingerprint, id(fingerprint));
    }

    private static MessageDigest md5() {
        try {
            return MessageDigest.getInstance("MD5");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 is required by the Java platform but is not available", e);
        }
    }
}
