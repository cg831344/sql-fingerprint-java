package com.github.cg831344.sqlfingerprint;

/**
 * Thrown when the upstream Go implementation would panic for the given input.
 *
 * <p>The upstream fingerprint is written into a buffer whose size is the input
 * length plus one byte. A few inputs make the output grow instead of shrink
 * (for example a compact value list such as {@code a in(1)}, which becomes the
 * longer {@code a in(?+)}), and Go then fails with an index-out-of-range
 * panic. This library reports the same condition through this exception
 * instead of returning a truncated or otherwise invented fingerprint.</p>
 *
 * <p>The message never contains the SQL text or the fingerprint.</p>
 */
public class UpstreamPanicException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public UpstreamPanicException(String message) {
        super(message);
    }
}
