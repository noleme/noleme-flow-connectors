package com.noleme.flow.playground.module.shop.order;

import com.noleme.flow.FlowOut;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;

/**
 * What makes an order valid.
 *
 * @param minAmount in cents
 */
public record OrderCheck(long minAmount, List<Currency> currencies)
{
    private static final Logger logger = LoggerFactory.getLogger(OrderCheck.class);

    public record Rejected(Order order, String reason) {}
    public record Checked(FlowOut<Order> valid, FlowOut<Rejected> rejected) {}

    private record Reviewed(Order order, Optional<String> reason) {}

    public OrderCheck
    {
        currencies = List.copyOf(currencies);
    }

    public Checked check(FlowOut<Order> orders)
    {
        var reviewed = orders.pipe(order -> new Reviewed(order, this.reason(order))).name("check amount and currency");
        return new Checked(
            reviewed.interruptIf(review -> review.reason().isPresent()).pipe(Reviewed::order),
            reviewed.interruptIf(review -> review.reason().isEmpty()).pipe(review -> {
                logger.warn("{} is rejected: {}", review.order().id(), review.reason().get());
                return new Rejected(review.order(), review.reason().get());
            })
        );
    }

    /** Why it's rejected. Empty if it's valid. */
    private Optional<String> reason(Order order)
    {
        if (order.amount() < this.minAmount)
            return Optional.of("amount below " + this.minAmount);
        if (!this.currencies.contains(order.currency()))
            return Optional.of("no " + order.currency() + " here");
        return Optional.empty();
    }
}
