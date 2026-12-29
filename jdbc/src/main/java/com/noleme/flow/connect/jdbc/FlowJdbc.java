package com.noleme.flow.connect.jdbc;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.loader.Loader;
import com.noleme.flow.actor.transformer.Transformer;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SQL databases. The {@link DataSource} is given: a flow opens connections with it, and the runtime closes them.
 */
public final class FlowJdbc
{
    private FlowJdbc() {}

    /**
     * Runs a query on an open connection: {@code connection.open(FlowJdbc.query("select …"))}. Its rows are read as they
     * are needed, however many there are. Nothing is committed: {@link #writeAll} is for what changes the database.
     * <p>
     * A driver may still load every row at once, unless its settings say otherwise. PostgreSQL's doesn't.
     */
    public static Transformer<Connection, ResultSet> query(String sql)
    {
        return query(sql, _ -> {});
    }

    /**
     * @param parameters sets the values of the query's {@code ?}
     */
    public static Transformer<Connection, ResultSet> query(String sql, Parameters parameters)
    {
        return query(sql, parameters, JdbcProperties.DEFAULT);
    }

    /** Same as {@link #query(String, Parameters)}, with properties of your own. */
    public static Transformer<Connection, ResultSet> query(String sql, Parameters parameters, JdbcProperties properties)
    {
        return connection -> {
            /* Without a transaction, PostgreSQL's driver loads every row at once */
            connection.setAutoCommit(false);
            var statement = connection.prepareStatement(sql);
            try {
                statement.setFetchSize(properties.fetchSize());
                statement.closeOnCompletion();
                parameters.set(statement);
                return statement.executeQuery();
            }
            catch (Exception e) {
                statement.close();
                throw e;
            }
        };
    }

    /**
     * Streams the rows of a query.
     *
     * @param row what to make of a row. It can't be the result set itself, which moves on to the next one
     */
    public static <O> Transformer<ResultSet, Generator<O>> rows(Row<O> row)
    {
        return rows -> () -> rows.next() ? Next.item(row.read(rows)) : Next.end();
    }

    /**
     * Runs a query for a value, and gives its rows: none, one or several. It takes a connection for each value: a stream's
     * {@code maxParallelism} has to be below the size of the pool.
     */
    public static <I, O> Transformer<I, List<O>> lookup(DataSource database, String sql, Binding<I> binding, Row<O> row)
    {
        return value -> {
            try (var connection = database.getConnection();
                 var statement = connection.prepareStatement(sql)) {
                binding.bind(statement, value);
                try (var rows = statement.executeQuery()) {
                    var found = new ArrayList<O>();
                    while (rows.next())
                        found.add(row.read(rows));
                    return found;
                }
            }
        };
    }

    /**
     * Runs a statement for each value, all of them in one transaction: either every value is written, or none.
     * <p>
     * A run that is started again writes the same values again: the statement tells what to do with what is there already,
     * e.g. {@code insert … on conflict (id) do update set …}.
     */
    public static <I, C extends Collection<I>> Loader<C> writeAll(DataSource database, String sql, Binding<I> binding)
    {
        return values -> {
            try (var connection = database.getConnection()) {
                connection.setAutoCommit(false);
                try (var statement = connection.prepareStatement(sql)) {
                    for (var value : values)
                    {
                        binding.bind(statement, value);
                        statement.addBatch();
                    }
                    statement.executeBatch();
                    connection.commit();
                }
                catch (Throwable e) {
                    try {
                        connection.rollback();
                    }
                    /* The connection may be why the values weren't written */
                    catch (SQLException rollback) {
                        e.addSuppressed(rollback);
                    }
                    throw e;
                }
            }
        };
    }

    /**
     * Makes a map of a row, with its values by the names of its columns, in their order: {@code rows(FlowJdbc::asMap)}.
     */
    public static Map<String, Object> asMap(ResultSet row) throws SQLException
    {
        var columns = row.getMetaData();
        var values = new LinkedHashMap<String, Object>();
        for (int i = 1; i <= columns.getColumnCount(); i++)
            values.put(columns.getColumnLabel(i), row.getObject(i));
        return values;
    }

    @FunctionalInterface
    public interface Parameters
    {
        void set(PreparedStatement statement) throws SQLException;
    }

    @FunctionalInterface
    public interface Binding<I>
    {
        void bind(PreparedStatement statement, I value) throws SQLException;
    }

    @FunctionalInterface
    public interface Row<O>
    {
        O read(ResultSet row) throws SQLException;
    }
}
