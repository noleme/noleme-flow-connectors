package com.noleme.flow.playground.module.shop.order;

import java.time.Instant;

/** @param amount in cents */
public record Order(String id, String customer, long amount, Currency currency, Instant at)
{
    public Order withAmount(long amount, Currency currency)
    {
        return new Order(this.id, this.customer, amount, currency, this.at);
    }
}
