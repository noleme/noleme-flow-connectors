package com.noleme.flow.playground.module.shop.customer;

import com.noleme.flow.playground.module.shop.order.Order;

import java.util.Collection;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** @param amount in cents */
public record CustomerTotal(String customer, int orders, long amount)
{
    /** One for each customer, by name. */
    public static List<CustomerTotal> of(Collection<Order> orders)
    {
        return orders.stream()
            .collect(Collectors.groupingBy(Order::customer, TreeMap::new, Collectors.toList()))
            .entrySet().stream()
            .map(one -> new CustomerTotal(one.getKey(), one.getValue().size(), one.getValue().stream().mapToLong(Order::amount).sum()))
            .toList()
        ;
    }
}
