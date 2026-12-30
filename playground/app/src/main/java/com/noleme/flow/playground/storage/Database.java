package com.noleme.flow.playground.storage;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.sql.DataSource;

/**
 * Where the application keeps its own data. The databases that a flow reads or writes are something else.
 * <p>
 * The same statements run on both kinds. A change is one conditional statement, never a read followed by a write that depends on it:
 * SQLite would hide the mistake, as it has one writer at a time, and PostgreSQL would lose data.
 */
public final class Database
{
    private final Kind kind;
    private final DataSource source;

    public Database(Kind kind, DataSource source)
    {
        this.kind = Objects.requireNonNull(kind, "kind cannot be null");
        this.source = Objects.requireNonNull(source, "source cannot be null");
    }

    public Kind kind()
    {
        return this.kind;
    }

    /** How many rows it changed. */
    public int update(String sql, Object... values)
    {
        try (var connection = this.source.getConnection(); var statement = prepare(connection, sql, values)) {
            return statement.executeUpdate();
        }
        catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public <T> List<T> query(String sql, Row<T> row, Object... values)
    {
        try (var connection = this.source.getConnection(); var statement = prepare(connection, sql, values); var rows = statement.executeQuery()) {
            var all = new ArrayList<T>();
            while (rows.next())
                all.add(row.read(rows));
            return List.copyOf(all);
        }
        catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static PreparedStatement prepare(Connection connection, String sql, Object... values) throws SQLException
    {
        var statement = connection.prepareStatement(sql);
        for (int i = 0; i < values.length; i++)
            statement.setObject(i + 1, values[i]);
        return statement;
    }

    public enum Kind { SQLITE, POSTGRESQL }

    @FunctionalInterface
    public interface Row<T>
    {
        T read(ResultSet row) throws SQLException;
    }
}
