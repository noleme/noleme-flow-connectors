package com.noleme.flow.playground.module.shop.order;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.playground.module.shop.order.OrderCheck.Checked;
import com.noleme.flow.slice.Slice;

import java.util.List;

/**
 * Separates the valid orders from the others, and tells why each one is rejected.
 */
public final class ShopCheckOrders extends Slice<FlowOut<Order>, Checked>
{
    private final OrderCheck check;

    public ShopCheckOrders(
        @JsonPropertyDescription("In cents: a smaller order is rejected") @JsonProperty(defaultValue = "0") @Limits(min = 0) long minAmount,
        @JsonPropertyDescription("Orders in any other currency are rejected") List<Currency> currencies
    )
    {
        super("check orders");
        this.check = new OrderCheck(minAmount, currencies);
    }

    @Override
    protected Checked define(FlowOut<Order> orders)
    {
        return this.check.check(orders);
    }
}
