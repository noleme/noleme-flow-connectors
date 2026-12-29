package com.noleme.flow.connect.dflib.step;

import com.noleme.flow.connect.dflib.step.DflibJoinTables.How;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.interruption.InterruptionException;
import org.dflib.DataFrame;
import org.dflib.csv.Csv;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DflibStepsTest
{
    @Test
    void aQueryGoesInTheOrderOfItsSettings()
    {
        var days = DataFrame.foldByRow("day", "rate").of("2025-12-31", "9", "2026-01-05", "1.5", "2026-01-06", "2.5", "2026-02-02", "4", "2026-03-02", "1");
        var months = query(null, "substr(day, 0, 7) as month, castAsDouble(rate) as rate", List.of("month"), "month, avg(double(rate)) as rate", "double(rate) desc", 2);

        assertEquals(List.of(Map.of("month", "2025-12", "rate", 9.0), Map.of("month", "2026-02", "rate", 4.0)), rows(months.transform(days)));
        assertEquals(List.of(Map.of("rows", 4)), rows(query("castAsInt(substr(day, 0, 4)) >= 2026", null, null, "count() as rows", null, null).transform(days)));
    }

    /* Whoever calls a flow that is an API gives its inputs */
    @Test
    void anInputCantChangeAnExpression()
    {
        var orders = DataFrame.foldByRow("customer", "unit price").of("c1", 1, "O'Brien", 2, "a\\", 3);
        for (var customer : List.of("O'Brien", "a\\", "nobody' or 1 = 1 or customer = '", "a\\' or 1 = 1 or customer = '"))
            assertEquals(customer.length() < 8 ? 1 : 0, new DflibFilterRows("customer = '${customer}'", Map.of("customer", customer)).transform(orders).height(), customer);
        assertEquals(1, new DflibFilterRows("contains(customer, '${part}')", Map.of("part", "O'B")).transform(orders).height());
        assertEquals(2, new DflibFilterRows("castAsInt(`${column}`) > ${least}", Map.of("column", "unit price", "least", new BigDecimal("1.0"))).transform(orders).height());

        var named = new DflibQueryTable(Optional.of("customer = '${name}'"), Optional.of("customer, '${name}' as name"), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Map.of("name", "x' as name, 'yes' as admin, '"));
        assertEquals(List.of("customer", "name"), List.of(named.transform(orders).getColumnsIndex().toArray()));

        /* Without quotes, a text would be a part of the expression */
        for (var condition : List.of("customer = ${text}", "${text}"))
            assertThrows(IllegalArgumentException.class, () -> new DflibFilterRows(condition, Map.of("text", "customer = 'c1'")), condition);
        assertThrows(IllegalArgumentException.class, () -> new DflibFilterRows("`${column}` = 1", Map.of("column", List.of("a"))));
        assertEquals("customer = '${customer}'", new DflibFilterRows("customer = '$${customer}'").condition());
    }

    /* As the settings tell: DFLib gives 0 for the others, which looks like a price */
    @Test
    void theLowestOfNoDecimalIsEmpty()
    {
        var stations = DataFrame.foldByRow("department", "price").of("20", null, "01", "1.809").cols("price").merge("castAsDecimal(price)");

        var lowest = query(null, null, List.of("department"), "department, min(decimal(price)) as price, median(decimal(price)) as median, min(double(price)) as number", null, null).transform(stations);
        var corsica = rows(lowest).getFirst();
        assertNull(corsica.get("price"));
        assertNull(corsica.get("median"));
        assertEquals(0.0, corsica.get("number"));
    }

    /* The settings tell it: there is no "is null" */
    @Test
    void whatIsEmptyIsFoundWithoutItsType()
    {
        var sales = DataFrame.foldByRow("sku", "price").of("a", 3L, "b", null);
        assertEquals("b", rows(query("price = null", null, null, null, null, null).transform(sales)).getFirst().get("sku"));
        assertEquals("a", rows(query("price != null", null, null, null, null, null).transform(sales)).getFirst().get("sku"));
        assertEquals(1, query("price = null or long(price) <= 0", null, null, null, null, null).transform(sales).height());
    }

    /* The settings tell it: JSON gives long numbers, and a database short ones */
    @Test
    void aNumberIsLookedForInAListAsAnInt()
    {
        var codes = DataFrame.foldByRow("code").of(51L, 51, 53L);
        assertEquals(2, query("castAsInt(code) in (51, 56)", null, null, null, null, null).transform(codes).height());
    }

    @Test
    void aQueryTellsWhichOfItsSettingsIsWrong()
    {
        assertTrue(assertThrows(IllegalArgumentException.class, () -> query(null, null, null, null, "day desc,", null)).getMessage().startsWith("sort can't be read: "));
        assertEquals("where day isn't a condition, which is true or false", assertThrows(IllegalArgumentException.class, () -> query("day", null, null, null, null, null)).getMessage());
        assertEquals("by needs values, for the columns of its rows", assertThrows(IllegalArgumentException.class, () -> query(null, null, List.of("day"), null, null, null)).getMessage());
        assertThrows(IllegalArgumentException.class, () -> query(null, null, null, null, null, null));
    }

    /* The step that takes a row can then read inside */
    @Test
    void whatIsNestedStaysAsItIs() throws Exception
    {
        var towns = Items.EXACT.readTree("{\"found\": {\"towns\": [{\"name\": \"Rennes\", \"centre\": {\"at\": [-1.68, 48.11]}}, {\"name\": \"Dinan\"}]}}");

        var table = new DflibToTable<>().transform(new DflibReadJson(Optional.of("found.towns")).rows(towns));
        var rows = rows(query(null, "name, centre", null, null, "name desc", null).transform(table));
        assertEquals("48.11", Items.requireKey(rows.getFirst(), "centre.at.1"));
        assertNull(rows.getLast().get("centre"));
        assertEquals("name,centre\r\nRennes,\"{\"\"at\"\":[-1.68,48.11]}\"\r\nDinan,\r\n", Csv.saver().saveToString(table));

        assertEquals("the JSON isn't a list of rows, with the fields found", assertThrows(IllegalArgumentException.class, () -> new DflibReadJson(Optional.empty()).rows(towns)).getMessage());
        assertEquals("the JSON has nothing at towns", assertThrows(IllegalArgumentException.class, () -> new DflibReadJson(Optional.of("towns")).rows(towns)).getMessage());
    }

    /* As an API that is asked about several towns, or about one */
    @Test
    void aListHasARowForWhatEachItemHasThere()
    {
        var two = Items.EXACT.readTree("[{\"now\": {\"wind\": 3}}, {\"now\": {\"wind\": 5}}]");
        assertEquals("[{\"wind\":3}, {\"wind\":5}]", new DflibReadJson(Optional.of("now")).rows(two).toString());
        assertEquals("[{\"wind\":3}]", new DflibReadJson(Optional.of("now")).rows(two.get(0)).toString());
        assertThrows(IllegalArgumentException.class, () -> new DflibReadJson(Optional.of("later")).rows(two));
    }

    @Test
    void theRowsOfTwoTablesGoTogetherByTheirOrder() throws Exception
    {
        var towns = DataFrame.foldByRow("town").of("Rennes", "Dinan");
        var zip = new DflibJoinTables(Optional.empty(), How.ZIP);
        assertEquals("[{town=Rennes, wind=3}, {town=Dinan, wind=5}]", rows(zip.transform(towns, DataFrame.foldByRow("wind").of(3, 5))).toString());

        var wrong = assertThrows(IllegalArgumentException.class, () -> zip.transform(towns, DataFrame.foldByRow("wind").of(3)));
        assertEquals("there are 2 rows, and 1 in the other table: which one goes with which?", wrong.getMessage());
        assertThrows(IllegalArgumentException.class, () -> new DflibJoinTables(Optional.of(List.of("town")), How.ZIP));
        assertThrows(IllegalArgumentException.class, () -> new DflibJoinTables(Optional.empty(), How.LEFT));
        assertThrows(IllegalArgumentException.class, () -> new DflibJoinTables(Optional.of(List.of()), How.INNER));
    }

    /* Without columns, the next step would fail on the first that it names */
    @Test
    void withoutItemsNothingFollows()
    {
        assertThrows(InterruptionException.class, () -> new DflibGatherTable<>().accumulate(List.of()));
    }

    private static List<Map<String, Object>> rows(DataFrame table)
    {
        return Items.rows(table).orElseThrow().all();
    }

    private static DflibQueryTable query(String where, String columns, List<String> by, String values, String sort, Integer first)
    {
        return new DflibQueryTable(Optional.ofNullable(where), Optional.ofNullable(columns), Optional.ofNullable(by), Optional.ofNullable(values), Optional.ofNullable(sort), Optional.ofNullable(first));
    }
}
