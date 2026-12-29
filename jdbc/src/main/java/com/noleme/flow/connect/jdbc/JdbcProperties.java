package com.noleme.flow.connect.jdbc;

/**
 * How queries are read. {@link #DEFAULT} suits most flows.
 *
 * @param fetchSize how many rows a driver reads ahead
 */
public record JdbcProperties(int fetchSize)
{
    public static final JdbcProperties DEFAULT = new JdbcProperties(1000);

    public JdbcProperties
    {
        if (fetchSize < 1)
            throw new IllegalArgumentException("fetchSize is 1 or more");
    }
}
