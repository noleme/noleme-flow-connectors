package com.noleme.flow.playground.module.shop.order;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;

/**
 * Tells whether an order is over a given amount.
 */
public record ShopIsOver(@JsonPropertyDescription("In cents") long amount) implements Transformer<Order, Boolean>
{
    @Override
    public Boolean transform(Order order)
    {
        return order.amount() > this.amount;
    }
}
