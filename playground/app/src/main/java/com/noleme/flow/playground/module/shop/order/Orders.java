package com.noleme.flow.playground.module.shop.order;

import com.noleme.flow.playground.module.shop.customer.Customer;

import java.time.Instant;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

/** Made-up ones. */
public final class Orders
{
    private static final Instant FIRST = Instant.parse("2026-12-26T08:00:00Z");

    private Orders() {}

    /** @param seed the same one makes the same orders */
    public static List<Order> make(int howMany, int seed)
    {
        var random = new Random(seed);
        var customers = Customer.all();
        return IntStream.rangeClosed(1, howMany)
            .mapToObj(i -> new Order("order-" + i, customers.get(random.nextInt(customers.size())).name(), random.nextLong(100, 20_000), Currency.values()[random.nextInt(3)], FIRST.plusSeconds(i * 60L)))
            .toList()
        ;
    }
}
