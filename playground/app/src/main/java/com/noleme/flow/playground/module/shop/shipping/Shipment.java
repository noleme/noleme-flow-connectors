package com.noleme.flow.playground.module.shop.shipping;

import com.noleme.flow.FlowOut;
import com.noleme.flow.playground.module.shop.order.Order;

import java.time.LocalDate;
import java.time.ZoneOffset;

public record Shipment(String order, String customer, Carrier carrier, LocalDate arrives)
{
    /* Who lives on an island, where only the post goes */
    private static final String ISLANDER = "farid";

    public record Routed(FlowOut<Order> courier, FlowOut<Order> post) {}

    /** Fails if the carrier doesn't go there. */
    public static Shipment of(Order order, Carrier by)
    {
        if (!goesTo(by, order.customer()))
            throw new IllegalStateException("No courier goes to " + order.customer());
        return new Shipment(order.id(), order.customer(), by, order.at().atZone(ZoneOffset.UTC).toLocalDate().plusDays(by.days()));
    }

    /** @param from the amount, in cents, from which a courier is worth it */
    public static Routed route(FlowOut<Order> orders, long from)
    {
        return new Routed(
            orders.interruptIf(order -> !isForCourier(order, from)),
            orders.interruptIf(order -> isForCourier(order, from))
        );
    }

    private static boolean isForCourier(Order order, long from)
    {
        return order.amount() >= from && goesTo(Carrier.COURIER, order.customer());
    }

    private static boolean goesTo(Carrier carrier, String customer)
    {
        return switch (carrier) {
            case COURIER -> !customer.equals(ISLANDER);
            case POST -> true;
        };
    }
}
