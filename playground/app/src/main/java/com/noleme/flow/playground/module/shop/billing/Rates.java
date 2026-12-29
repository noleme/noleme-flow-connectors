package com.noleme.flow.playground.module.shop.billing;

import com.noleme.flow.playground.module.shop.order.Currency;
import com.noleme.flow.playground.module.shop.order.Order;

import java.util.Map;

/** @param rates how much of each currency one euro is worth */
public record Rates(Map<Currency, Double> rates)
{
    /** Made up. */
    public static final Rates SAMPLE = new Rates(Map.of(Currency.EUR, 1., Currency.USD, 1.25, Currency.GBP, 0.8));

    public Rates
    {
        rates = Map.copyOf(rates);
    }

    public Order convert(Order order, Currency to)
    {
        return order.withAmount(Math.round(order.amount() / this.rates.get(order.currency()) * this.rates.get(to)), to);
    }
}
