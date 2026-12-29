package com.noleme.flow.playground.module.shop.order;

import com.noleme.flow.actor.accumulator.Accumulator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;

/**
 * Logs how many orders it would save, and gives that number.
 */
public record ShopSaveOrders() implements Accumulator<Order, Integer>
{
    private static final Logger logger = LoggerFactory.getLogger(ShopSaveOrders.class);

    @Override
    public Integer accumulate(Collection<Order> orders)
    {
        logger.info("Would save {} orders in one transaction", orders.size());
        return orders.size();
    }
}
