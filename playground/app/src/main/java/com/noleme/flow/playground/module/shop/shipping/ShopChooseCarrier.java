package com.noleme.flow.playground.module.shop.shipping;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.playground.module.shop.order.Order;
import com.noleme.flow.playground.module.shop.shipping.Shipment.Routed;
import com.noleme.flow.slice.Slice;

/**
 * Separates the orders that go by courier from those that go by post.
 */
public final class ShopChooseCarrier extends Slice<FlowOut<Order>, Routed>
{
    private final long courierFrom;

    public ShopChooseCarrier(@JsonPropertyDescription("In cents: orders of this amount or more go by courier") @JsonProperty(defaultValue = "10000") @Limits(min = 0) long courierFrom)
    {
        super("choose carrier");
        this.courierFrom = courierFrom;
    }

    @Override
    protected Routed define(FlowOut<Order> orders)
    {
        return Shipment.route(orders, this.courierFrom);
    }
}
