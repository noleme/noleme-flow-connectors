package com.noleme.flow.connect.jdbc;

import com.noleme.flow.connect.module.secret.SecretResolver;
import io.agroal.api.AgroalDataSource;
import io.agroal.api.configuration.supplier.AgroalDataSourceConfigurationSupplier;
import io.agroal.api.security.NamePrincipal;
import io.agroal.api.security.SimplePassword;

import java.sql.Driver;
import java.sql.SQLException;
import java.util.ServiceLoader;
import javax.sql.DataSource;

/**
 * Agroal is an optional dependency: only this class names it, so that a flow can be checked without it.
 */
final class AgroalPool
{
    private AgroalPool() {}

    @SuppressWarnings("unchecked")
    static <P extends DataSource & AutoCloseable> P of(JdbcDatabase database, SecretResolver secrets) throws SQLException
    {
        var driver = ServiceLoader.load(Driver.class, AgroalPool.class.getClassLoader()).stream()
            .map(ServiceLoader.Provider::get)
            .filter(one -> accepts(one, database.url()))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("no driver here takes " + database.url().split("[?;]")[0]))
        ;
        return (P) AgroalDataSource.from(new AgroalDataSourceConfigurationSupplier().connectionPoolConfiguration(pool -> pool
            .maxSize(database.maxConnections())
            .acquisitionTimeout(database.timeout())
            .connectionFactoryConfiguration(connection -> {
                connection.jdbcUrl(database.url()).connectionProviderClass(driver.getClass());
                database.initialSql().ifPresent(connection::initialSql);
                database.user().ifPresent(user -> connection.principal(new NamePrincipal(user)));
                database.password().ifPresent(password -> connection.credential(new SimplePassword(secrets.require(password.secret()))));
                return connection;
            })
        ));
    }

    private static boolean accepts(Driver driver, String url)
    {
        try {
            return driver.acceptsURL(url);
        }
        catch (SQLException _) {
            return false;
        }
    }
}
