package com.noleme.flow.playground.module.shop.billing;

import com.noleme.flow.playground.module.shop.order.Currency;
import com.noleme.flow.playground.module.shop.order.Order;

import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * Its amounts are in cents.
 *
 * @param vat what is in the total for the state
 */
public record Invoice(String number, String customer, long net, long vat, long total, Currency currency, LocalDate due)
{
    /** @param vatPercent on top of the net amount. What the customer pays has it already */
    public static Invoice of(Order order, int vatPercent, int daysToPay)
    {
        long net = Math.round(order.amount() * 100. / (100 + vatPercent));
        return new Invoice(
            "invoice-" + order.id(),
            order.customer(),
            net,
            order.amount() - net,
            order.amount(),
            order.currency(),
            order.at().atZone(ZoneOffset.UTC).toLocalDate().plusDays(daysToPay)
        );
    }
}
