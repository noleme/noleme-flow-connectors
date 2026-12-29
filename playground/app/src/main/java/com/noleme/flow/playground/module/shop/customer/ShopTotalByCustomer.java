package com.noleme.flow.playground.module.shop.customer;

import com.noleme.flow.actor.accumulator.Accumulator;
import com.noleme.flow.playground.module.shop.order.Order;

import java.util.Collection;

/**
 * Adds up the orders of each customer.
 */
public record ShopTotalByCustomer() implements Accumulator<Order, Collection<CustomerTotal>>
{
    @Override
    public Collection<CustomerTotal> accumulate(Collection<Order> orders)
    {
        return CustomerTotal.of(orders);
    }
}
