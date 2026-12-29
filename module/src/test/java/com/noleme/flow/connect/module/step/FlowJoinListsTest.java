package com.noleme.flow.connect.module.step;

import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.connect.module.step.FlowJoinLists.How;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FlowJoinListsTest
{
    private static final List<Order> ORDERS = List.of(new Order("a", 1, "ada"), new Order("b", 2, "bob"), new Order("c", 1, "ada"));
    private static final List<Map<String, String>> CUSTOMERS = List.of(Map.of("customer", "ada", "id", "C1"), Map.of("customer", "chloe", "id", "C3"));

    @Test
    void itemsMatchByTheirKey()
    {
        assertEquals("""
            [{"id":"a","amount":1,"customer":"ada","other_id":"C1"}, {"id":"c","amount":1,"customer":"ada","other_id":"C1"}]""", by(How.KEYED, "customer").transform(ORDERS, CUSTOMERS).toString());
        assertEquals(List.of("a", "c", "b"), ids(by(How.KEYED_LEFT, "customer").transform(List.of(ORDERS.get(0), ORDERS.get(2), ORDERS.get(1)), CUSTOMERS)));
        assertEquals(List.of(ORDERS.get(1)), by(How.EXCEPT, "customer").transform(ORDERS, CUSTOMERS));
        /* A number, and a text of it */
        assertEquals(List.of("b"), ids(new FlowJoinLists<>(How.KEYED, Optional.of("amount"), Optional.of("n"), 100).transform(ORDERS, List.of(Map.of("n", "2")))));
        assertEquals(List.of(), by(How.KEYED, "customer").transform(ORDERS, List.of()));
    }

    @Test
    void listsArePutTogetherWithoutAKey()
    {
        assertEquals(List.of(1, 2, 3), without(How.CONCATENATE).transform(List.of(1, 2), List.of(3)));
        assertEquals("""
            [{"id":"a","amount":1,"customer":"ada","value":7}]""", without(How.ZIP).transform(ORDERS.subList(0, 1), List.of(7)).toString());
        assertEquals(6, without(How.CROSS).transform(ORDERS, CUSTOMERS).size());
    }

    @Test
    void whatIsAMistakeIsRefused()
    {
        assertThrows(IllegalArgumentException.class, () -> without(How.ZIP).transform(ORDERS, CUSTOMERS), "of two lengths");
        assertThrows(IllegalArgumentException.class, () -> by(How.KEYED, "client").transform(ORDERS, CUSTOMERS), "a key that no item has");
        assertThrows(IllegalArgumentException.class, () -> without(How.KEYED));
        assertThrows(IllegalArgumentException.class, () -> by(How.CONCATENATE, "customer"));
        var many = IntStream.range(0, 11).boxed().toList();
        assertThrows(IllegalArgumentException.class, () -> without(How.CROSS).transform(many, many));
    }

    private static List<String> ids(Collection<?> items)
    {
        return items.stream().map(item -> Items.fields(item).get("id").asString()).toList();
    }

    private static FlowJoinLists<Collection<?>, Collection<?>> by(How how, String on)
    {
        return new FlowJoinLists<>(how, Optional.of(on), Optional.empty(), 100);
    }

    private static FlowJoinLists<Collection<?>, Collection<?>> without(How how)
    {
        return new FlowJoinLists<>(how, Optional.empty(), Optional.empty(), 100);
    }

    private record Order(String id, int amount, String customer) {}
}
