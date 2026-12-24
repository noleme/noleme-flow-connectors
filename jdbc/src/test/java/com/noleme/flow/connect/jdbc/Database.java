package com.noleme.flow.connect.jdbc;

import org.sqlite.SQLiteDataSource;

import javax.sql.DataSource;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A database in a file, which counts the connections that a flow opened, and those that it didn't close. Its connections can be
 * told to fail.
 */
public final class Database
{
    private final DataSource source;
    private final AtomicInteger opened = new AtomicInteger();
    private final AtomicInteger open = new AtomicInteger();
    private final AtomicInteger mostOpen = new AtomicInteger();
    private volatile List<String> failing = List.of();

    public Database(Path file, String... statements) throws SQLException
    {
        var sqlite = new SQLiteDataSource();
        sqlite.setUrl("jdbc:sqlite:" + file);
        this.source = proxy(DataSource.class, sqlite, (method, call) -> method.equals("getConnection") ? this.counted((Connection) call.call()) : call.call());
        for (var statement : statements)
            this.execute(statement);
    }

    public DataSource source()
    {
        return this.source;
    }

    public void execute(String sql) throws SQLException
    {
        try (var connection = this.source.getConnection(); var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    public List<String> read(String sql) throws SQLException
    {
        try (var connection = this.source.getConnection(); var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
            var values = new ArrayList<String>();
            while (rows.next())
                values.add(rows.getString(1));
            return values;
        }
    }

    /**
     * Makes those methods of its connections fail, as if it had been cut off. None if there is nothing.
     */
    public void fail(String... methods)
    {
        this.failing = List.of(methods);
    }

    public int opened()
    {
        return this.opened.get();
    }

    public int stillOpen()
    {
        return this.open.get();
    }

    public int mostOpen()
    {
        return this.mostOpen.get();
    }

    private Connection counted(Connection connection)
    {
        this.opened.incrementAndGet();
        this.mostOpen.accumulateAndGet(this.open.incrementAndGet(), Math::max);
        return proxy(Connection.class, connection, (method, call) -> {
            if (this.failing.contains(method))
                throw new SQLException("cut off during " + method);
            if (method.equals("close") && !connection.isClosed())
                this.open.decrementAndGet();
            return call.call();
        });
    }

    @FunctionalInterface
    private interface Around
    {
        Object apply(String method, Callable<Object> call) throws Exception;
    }

    private static <T> T proxy(Class<T> type, T target, Around around)
    {
        InvocationHandler handler = (_, method, arguments) -> {
            try {
                return around.apply(method.getName(), () -> method.invoke(target, arguments));
            }
            catch (InvocationTargetException e) {
                throw e.getCause();
            }
        };
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }
}
