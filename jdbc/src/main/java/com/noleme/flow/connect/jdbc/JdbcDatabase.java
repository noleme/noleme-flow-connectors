package com.noleme.flow.connect.jdbc;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.connect.module.settings.Secret;

import java.sql.SQLException;
import java.time.Duration;
import java.util.Optional;
import javax.sql.DataSource;

/**
 * Where a database is, and how to log in to it, with the names of the secrets rather than their values.
 */
public record JdbcDatabase(
    @JsonPropertyDescription("The JDBC address, such as `jdbc:postgresql://localhost:5432/shop`. It can have settings of the driver, such as `?sslmode=require`") String url,
    Optional<String> user,
    Optional<Secret> password,
    @JsonPropertyDescription("The maximum number of open connections. Steps wait when all are in use") @JsonProperty(defaultValue = "10") @Limits(min = 1, max = 100) int maxConnections,
    @JsonPropertyDescription("How long to wait for a connection, before the step fails") @JsonProperty(defaultValue = "PT30S") Duration timeout,
    @JsonPropertyDescription("SQL to run on each new connection, such as `set search_path to sales` or `set statement_timeout to '5min'`") Optional<String> initialSql
) {
    /** A pool of connections, to close in the end. It connects when a step first needs it. */
    public <P extends DataSource & AutoCloseable> P open(SecretResolver secrets) throws SQLException
    {
        return AgroalPool.of(this, secrets);
    }
}
