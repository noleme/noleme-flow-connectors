package com.noleme.flow.playground.sample.demo;

import io.smallrye.mutiny.Multi;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** What customers order on the website of the shop, for a flow to follow. */
@OnlyWithDemo
@Path("demo/orders")
public class ShopOrders
{
    private static final Duration PACE = Duration.ofSeconds(1);
    /* The third order is sent twice, then every hundredth one from there */
    private static final int BETWEEN_REPEATS = 100;
    private static final int FIRST_REPEAT = 2;
    private static final List<String> CUSTOMERS = List.of("ada", "bob", "chloe", "dimitri", "emma", "farid");

    /**
     * An answer that never ends, with an order per line. Nothing keeps those that nobody listens to. Some come twice, as they do from a website
     * that isn't sure that they arrived.
     */
    @GET
    @Path("live")
    @Produces("application/x-ndjson")
    public Multi<Order> live()
    {
        return Multi.createFrom().ticks().every(PACE).onOverflow().drop()
            .onItem().transformToIterable(tick -> Collections.nCopies(tick % BETWEEN_REPEATS == FIRST_REPEAT ? 2 : 1, order()))
        ;
    }

    private static Order order()
    {
        var random = ThreadLocalRandom.current();
        var product = Product.ALL.get(random.nextInt(Product.ALL.size()));
        int quantity = random.nextInt(1, 4);
        return new Order(UUID.randomUUID().toString(), CUSTOMERS.get(random.nextInt(CUSTOMERS.size())), product.name(), quantity, quantity * product.price(), "EUR", Instant.now().truncatedTo(ChronoUnit.MILLIS));
    }

    /** @param amount in cents */
    public record Order(String id, String customer, String product, int quantity, long amount, String currency, Instant at) {}
}
