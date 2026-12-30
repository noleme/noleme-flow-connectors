package com.noleme.flow.playground.module.shop.billing;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.playground.module.shop.customer.Customer;
import com.noleme.flow.playground.module.shop.order.Order;

import java.util.List;

/**
 * Lowers the amount of an order according to the customer's loyalty tier. Nothing is taken off for a customer that isn't in the list.
 */
public record ShopDiscountOrder(
    @JsonPropertyDescription("Percent off for silver customers") @JsonProperty(defaultValue = "5") @Limits(min = 0, max = 100) int silver,
    @JsonPropertyDescription("Percent off for gold customers") @JsonProperty(defaultValue = "10") @Limits(min = 0, max = 100) int gold
) implements BiTransformer<Order, List<Customer>, Order> {
    @Override
    public Order transform(Order order, List<Customer> customers)
    {
        int percent = Customer.named(customers, order.customer()).map(customer -> switch (customer.tier()) {
            case NEW -> 0;
            case SILVER -> this.silver;
            case GOLD -> this.gold;
        }).orElse(0);
        return order.withAmount(order.amount() - Math.round(order.amount() * percent / 100.), order.currency());
    }
}
