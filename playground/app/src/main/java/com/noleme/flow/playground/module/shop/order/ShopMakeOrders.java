package com.noleme.flow.playground.module.shop.order;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.module.settings.Limits;

/**
 * Streams a given number of made-up orders.
 */
public record ShopMakeOrders<N extends Number>(
    @JsonPropertyDescription("The same seed makes the same orders") @JsonProperty(defaultValue = "1") int seed,
    @JsonPropertyDescription("The maximum number of orders: they are all in memory") @JsonProperty(defaultValue = "100000") @Limits(min = 1) int most
) implements Transformer<N, Generator<Order>>
{
    @Override
    public Generator<Order> transform(N howMany)
    {
        int count = howMany.intValue();
        if (count < 0 || count > this.most)
            throw new IllegalArgumentException("There can be 0 to " + this.most + " orders, not " + count);
        return new IterableGenerator<>(Orders.make(count, this.seed));
    }
}
