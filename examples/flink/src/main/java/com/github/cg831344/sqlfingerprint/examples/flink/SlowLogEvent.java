package com.github.cg831344.sqlfingerprint.examples.flink;

import java.io.Serializable;

/** One parsed slow-log line. Replace with the POJO your pipeline already uses. */
public class SlowLogEvent implements Serializable {
    private static final long serialVersionUID = 1L;

    private String source;
    private String dialect;
    private String database;
    private String sql;
    /** The collector already knows the statement was cut off. */
    private boolean truncated;
    /** The collector already knows the statement exceeds its size limit. */
    private boolean tooLong;
    private long execMs;
    private double cpuMs;

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getDialect() {
        return dialect;
    }

    public void setDialect(String dialect) {
        this.dialect = dialect;
    }

    public String getDatabase() {
        return database;
    }

    public void setDatabase(String database) {
        this.database = database;
    }

    public String getSql() {
        return sql;
    }

    public void setSql(String sql) {
        this.sql = sql;
    }

    public boolean isTruncated() {
        return truncated;
    }

    public void setTruncated(boolean truncated) {
        this.truncated = truncated;
    }

    public boolean isTooLong() {
        return tooLong;
    }

    public void setTooLong(boolean tooLong) {
        this.tooLong = tooLong;
    }

    public long getExecMs() {
        return execMs;
    }

    public void setExecMs(long execMs) {
        this.execMs = execMs;
    }

    public double getCpuMs() {
        return cpuMs;
    }

    public void setCpuMs(double cpuMs) {
        this.cpuMs = cpuMs;
    }
}
