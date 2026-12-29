package com.noleme.flow.playground.module.shop.shipping;

import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.playground.module.shop.order.Order;

/**
 * Ships an order, and tells when it arrives. Fails if the carrier doesn't go there.
 */
public record ShopShipOrder(Carrier by) implements Transformer<Order, Shipment>
{
    @Override
    public Shipment transform(Order order)
    {
        return Shipment.of(order, this.by);
    }
}
