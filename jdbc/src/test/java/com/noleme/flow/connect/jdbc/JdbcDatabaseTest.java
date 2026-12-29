package com.noleme.flow.connect.jdbc;

import com.noleme.flow.Flow;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.connect.jdbc.slice.JdbcQueryItems;
import com.noleme.flow.connect.jdbc.slice.JdbcQueryRows;
import com.noleme.flow.connect.jdbc.step.JdbcLookUpItem;
import com.noleme.flow.connect.jdbc.step.JdbcWriteItems;
import com.noleme.flow.connect.module.secret.SecretResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JdbcDatabaseTest
{
    private static final SecretResolver NO_SECRETS = _ -> Optional.empty();

    @Test
    void theStepsWorkOnWhatItOpens(@TempDir Path directory) throws Exception
    {
        DataSource opened;
        try (var shop = of("jdbc:sqlite:" + directory.resolve("shop.db")).open(NO_SECRETS)) {
            opened = shop;
            try (var connection = shop.getConnection(); var statement = connection.createStatement()) {
                statement.execute("create table orders (id integer, customer text)");
            }
            var written = Flow.from(() -> List.<Map<String, Object>>of(Map.of("id", 1, "customer", "ada"), Map.of("id", 2, "customer", "bob")).iterator())
                .stream(left -> () -> left.hasNext() ? Next.item(left.next()) : Next.end())
                .accumulate(new JdbcWriteItems<>(shop, "insert into orders values (:id, :customer)"))
                .collect();
            assertEquals(2, Flow.createPipeline(written).run().get(written));

            var rows = Flow.from(new JdbcQueryRows(shop, "select customer from orders order by id"));
            var all = rows.accumulate().collect();
            var again = rows.pipe(new JdbcQueryItems<>(shop, "select id from orders where customer = :customer")).accumulate().accumulate().collect();
            var found = Flow.from(() -> "bob").pipe(new JdbcLookUpItem<>(shop, "select id from orders where customer = :value")).collect();
            var output = Flow.createPipeline(all, again, found).run();
            assertEquals("[{customer=ada}, {customer=bob}]", output.get(all).toString());
            assertEquals("[[{id=1}], [{id=2}]]", output.get(again).toString());
            assertEquals("[{id=2}]", output.get(found).toString());
        }
        assertThrows(SQLException.class, opened::getConnection);
    }

    /* What is wrong is told without its settings, which may have a password in them */
    @Test
    void anAddressThatNoDriverTakesIsRefused()
    {
        var refused = assertThrows(IllegalArgumentException.class, () -> of("jdbc:other://shop?password=none").open(NO_SECRETS));
        assertEquals("no driver here takes jdbc:other://shop", refused.getMessage());
    }

    private static JdbcDatabase of(String url)
    {
        return new JdbcDatabase(url, Optional.empty(), Optional.empty(), 2, Duration.ofSeconds(5), Optional.empty());
    }
}
