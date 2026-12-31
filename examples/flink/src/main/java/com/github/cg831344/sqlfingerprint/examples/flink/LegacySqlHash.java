package com.github.cg831344.sqlfingerprint.examples.flink;

import java.io.Serializable;

/**
 * The hash the pipeline produces today. Plug in the exact function currently
 * used in production so that "old group" counts in the comparison are real.
 * The default implementation here is only a placeholder (MD5 of the raw SQL).
 */
public interface LegacySqlHash extends Serializable {
    String hash(String sql);
}
