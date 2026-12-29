package com.noleme.flow.playground.module.shop.billing;

import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.playground.module.shop.order.Currency;
import com.noleme.flow.playground.module.shop.order.Order;

/**
 * Converts the amount of an order into another currency.
 */
public record ShopConvertOrder(Currency to) implements BiTransformer<Order, Rates, Order>
{
    @Override
    public Order transform(Order order, Rates rates)
    {
        return rates.convert(order, this.to);
    }
}
