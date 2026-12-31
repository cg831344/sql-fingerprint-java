package com.github.cg831344.sqlfingerprint;

/**
 * The scanner cannot safely process the query. V2 uses this exception when
 * nested list subqueries exceed 128 levels, before exhausting the JVM stack.
 * The message never contains the SQL text or the fingerprint.
 */
public class UpstreamPanicException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public UpstreamPanicException(String message) {
        super(message);
    }
}
