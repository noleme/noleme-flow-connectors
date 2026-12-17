package com.noleme.flow.connect.tablesaw;

import org.junit.jupiter.api.Test;
import tech.tablesaw.api.BooleanColumn;
import tech.tablesaw.api.DateColumn;
import tech.tablesaw.api.IntColumn;
import tech.tablesaw.api.LongColumn;
import tech.tablesaw.api.Row;
import tech.tablesaw.api.StringColumn;
import tech.tablesaw.api.Table;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static tech.tablesaw.aggregate.AggregateFunctions.sum;

/**
 * What the docs say of Tablesaw: what its own methods give, and which of them change the table that they are called on.
 */
class TablesawMethodsTest
{
    @Test
    void rows()
    {
        gives(t -> t.where(t.stringColumn("name").isEqualTo("bob")), "2");
        gives(t -> t.where(t.longColumn("amount").isEqualTo(10)), "1");
        gives(t -> t.where(t.stringColumn("name").isIn("ada", "bob")), "1", "2");
        gives(t -> t.where(t.booleanColumn("paid").isTrue()), "1", "3");
        gives(t -> t.where(t.column("name").isMissing()), "3");
        gives(t -> t.where(t.booleanColumn("paid").isTrue().and(t.longColumn("amount").isGreaterThan(10))), "3");
        gives(t -> t.dropWhere(t.column("name").isMissing()), "1", "2");
        gives(Table::dropRowsWithMissingValues, "1", "2");
        gives(t -> t.copy().append(t).dropDuplicateRows(), "1", "2", "3");
        gives(t -> t.sortDescendingOn("amount"), "3", "2", "1");
        gives(t -> t.first(2), "1", "2");
    }

    @Test
    void columns()
    {
        assertEquals(List.of("id", "name"), kept(t -> t.selectColumns("id", "name")).columnNames());
        assertEquals(List.of("id", "amount", "paid", "at"), kept(t -> t.rejectColumns("name")).columnNames());
        assertEquals(List.of("ada", "bob", "?"), changed(t -> t.replaceColumn(t.stringColumn("name").copy().setMissingTo("?"))).stringColumn("name").asList());
        assertEquals(List.of("ADA", "BOB", ""), changed(t -> t.replaceColumn(t.stringColumn("name").map(String::toUpperCase))).stringColumn("name").asList());
        assertEquals(List.of("10 €", "20 €", "30 €"), changed(t -> t.replaceColumn(t.longColumn("amount").mapInto((Long a) -> a + " €", StringColumn.create("amount", t.rowCount())))).stringColumn("amount").asList());
        assertEquals(List.of("10", "20", "30"), kept(t -> Table.create(t.longColumn("amount").asStringColumn().setName("text"))).stringColumn("text").asList());
        assertEquals(LocalDate.of(2026, 12, 23), changed(t -> t.replaceColumn(t.stringColumn("at").mapInto(LocalDate::parse, DateColumn.create("at", t.rowCount())))).dateColumn("at").get(0));
        assertEquals(List.of("2026/12/23", "2026/12/24", "2026/12/25"), kept(t -> Table.create(t.stringColumn("at").map(at -> at.replaceAll("-", "/")))).stringColumn("at").asList());
        assertEquals(20, changed(t -> t.addColumns(t.longColumn("amount").multiply(2).setName("twice"))).doubleColumn("twice").get(0));
        assertEquals(List.of("FR", "FR", "FR"), changed(t -> t.addColumns(StringColumn.create("country", Collections.nCopies(t.rowCount(), "FR")))).stringColumn("country").asList());
        assertEquals(List.of("ada", "bob", ""), changed(t -> t.addColumns(t.column("name").copy().setName("other"))).stringColumn("other").asList());
        assertEquals(List.of(0, 1, 2), changed(t -> t.insertColumn(0, IntColumn.indexColumn("index", t.rowCount(), 0))).intColumn("index").asList());
        assertEquals(List.of("1 ada", "2 bob", "3 "), kept(t -> Table.create(StringColumn.create("both", t.stream().map(row -> row.getString("id") + " " + row.getString("name"))))).stringColumn("both").asList());
        assertTrue(orders().containsColumn("name") && !orders().containsColumn("nope"));
    }

    @Test
    void whatElseChangesTheTable()
    {
        changed(t -> {
            t.column("id").setName("order");
            return t;
        });
        changed(t -> {
            t.stringColumn("name").setMissingTo("?");
            return t;
        });
        changed(t -> {
            for (Row row : t)
                row.setLong("amount", row.getLong("amount") * 100);
            return t;
        });
        changed(t -> t.removeColumns("name"));
        changed(t -> t.retainColumns("name"));
        changed(t -> t.append(orders()));
        changed(t -> t.setName("orders"));
        /* A new table, with the same columns */
        changed(t -> {
            var other = t.reorderColumns("paid", "id", "name", "amount", "at");
            other.column("id").setName("order");
            return other;
        });
    }

    @Test
    void groups()
    {
        var sums = kept(t -> t.summarize("amount", sum).by("paid"));
        assertEquals(List.of("paid", "Sum [amount]"), sums.columnNames());
        assertEquals(List.of(20L, 40L), sums.doubleColumn("Sum [amount]").asLongColumn().asList().stream().sorted().toList());
    }

    private static void gives(UnaryOperator<Table> step, String... ids)
    {
        assertEquals(List.of(ids), kept(step).stringColumn("id").asList());
    }

    /* Another table is given: the first one is as it was */
    private static Table kept(UnaryOperator<Table> step)
    {
        var table = orders();
        var result = step.apply(table);
        assertEquals(text(orders()), text(table));
        return result;
    }

    /* The table that is given to the step is changed: it takes a Table::copy before, if another step reads it */
    private static Table changed(UnaryOperator<Table> step)
    {
        var table = orders();
        var result = step.apply(table);
        assertTrue(!text(orders()).equals(text(table)));

        var copied = orders();
        assertEquals(text(result), text(step.apply(copied.copy())));
        assertEquals(text(orders()), text(copied));
        return result;
    }

    private static String text(Table table)
    {
        return table.name() + table.structure().printAll() + table.printAll();
    }

    private static Table orders()
    {
        return Table.create(
            StringColumn.create("id", "1", "2", "3"),
            StringColumn.create("name", "ada", "bob", null),
            LongColumn.create("amount", 10, 20, 30),
            BooleanColumn.create("paid", true, false, true),
            StringColumn.create("at", "2026-12-23", "2026-12-24", "2026-12-25")
        );
    }
}
