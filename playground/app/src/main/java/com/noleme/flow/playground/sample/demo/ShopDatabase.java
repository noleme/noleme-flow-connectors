package com.noleme.flow.playground.sample.demo;

import io.quarkus.runtime.Startup;
import jakarta.annotation.PreDestroy;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.sqlite.SQLiteDataSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The database of the shop: an SQLite of its own, which is only in memory, and has nothing to do with that of the application. SQLite forgets
 * it with its last connection, so this keeps one open.
 */
@Startup
@Singleton
final class ShopDatabase
{
    private final Optional<Connection> connection;

    /* That of flows/shop/connections.yml. With 5,000 pages of 4 KB, it stops at 20 MB */
    static final String URL = "jdbc:sqlite:file:/demo-shop?vfs=memdb&busy_timeout=10000&transaction_mode=IMMEDIATE&max_page_count=5000";
    /* live-orders never stops */
    private static final String ONLY_THE_LATEST = """
        create trigger only_the_latest after insert on orders when (select count(*) from orders) > 1000
        begin delete from orders where rowid = (select min(rowid) from orders); end;
        """;

    record Order(String customer, BigDecimal amount, String currency, Optional<String> at) {}
    record Priced(String sku, String name, BigDecimal price, Optional<BigDecimal> before) {}

    private interface Row<T>
    {
        T of(ResultSet row) throws SQLException;
    }

    ShopDatabase(@ConfigProperty(name = "playground.demo") boolean isDemo) throws SQLException, IOException
    {
        this.connection = isDemo ? Optional.of(filled()) : Optional.empty();
    }

    /** The latest first, whatever their dates. */
    List<Order> latestOrders(int most)
    {
        return this.read("select customer, amount, currency, strftime('%Y-%m-%dT%H:%M:%SZ', at) as at from orders order by rowid desc limit " + most, row ->
            new Order(row.getString("customer"), BigDecimal.valueOf(row.getLong("amount"), 2), row.getString("currency"), Optional.ofNullable(row.getString("at")))
        );
    }

    List<Priced> products()
    {
        return this.read("select sku, name, price, nullif(former_price, price) as before from products order by sku limit 100", row -> {
            var before = Optional.ofNullable(row.getObject("before")).map(price -> BigDecimal.valueOf(((Number) price).longValue(), 2));
            return new Priced(row.getString("sku"), row.getString("name"), BigDecimal.valueOf(row.getLong("price"), 2), before);
        });
    }

    @PreDestroy
    void close() throws SQLException
    {
        if (this.connection.isPresent())
            this.connection.get().close();
    }

    /* A flow can do what it wants there, such as dropping a table: the page then shows nothing of it */
    private synchronized <T> List<T> read(String sql, Row<T> row)
    {
        try (var statement = this.connection.orElseThrow().createStatement(); var found = statement.executeQuery(sql)) {
            var all = new ArrayList<T>();
            while (found.next())
                all.add(row.of(found));
            return all;
        }
        catch (SQLException e) {
            return List.of();
        }
    }

    private static Connection filled() throws SQLException, IOException
    {
        var source = new SQLiteDataSource();
        source.setUrl(URL);
        var connection = source.getConnection();
        try (var sql = ShopDatabase.class.getResourceAsStream("/demo/shop.sql"); var statement = connection.createStatement()) {
            /* After a reload in the dev mode, a flow may still have it open */
            if (statement.executeQuery("select 1 from sqlite_master").next())
                return connection;
            /* The same file fills the PostgreSQL of compose.yaml. SQLite numbers such a key without being told */
            statement.executeUpdate(new String(sql.readAllBytes(), StandardCharsets.UTF_8).replace(" generated always as identity", ""));
            statement.executeUpdate(ONLY_THE_LATEST);
        }
        return connection;
    }
}
