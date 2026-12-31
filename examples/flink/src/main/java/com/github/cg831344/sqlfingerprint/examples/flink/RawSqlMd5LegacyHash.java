package com.github.cg831344.sqlfingerprint.examples.flink;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Placeholder legacy hash: MD5 of the raw SQL. Replace with the production function. */
public class RawSqlMd5LegacyHash implements LegacySqlHash {
    private static final long serialVersionUID = 1L;

    @Override
    public String hash(String sql) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(sql.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(32);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
