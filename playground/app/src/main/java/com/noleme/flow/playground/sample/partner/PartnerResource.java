package com.noleme.flow.playground.sample.partner;

import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.ServiceUnavailableException;
import org.jboss.resteasy.reactive.RestQuery;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** The API of a partner of the shop, for the sample flows to ask. It is made up. */
@Path("partner")
public class PartnerResource
{
    private final Map<String, Instant> refused = new ConcurrentHashMap<>();

    private static final int PAGE = 10;
    /* How long the calls for a product are answered after one that was refused */
    private static final Duration PATIENCE = Duration.ofMinutes(1);

    record Page(List<Product> items, Optional<String> next) {}

    @GET
    @Path("products")
    public Page products(@RestQuery @DefaultValue("1") int page)
    {
        var all = Product.ALL;
        int from = Math.clamp((page - 1L) * PAGE, 0, all.size());
        int to = Math.min(from + PAGE, all.size());
        return new Page(all.subList(from, to), to < all.size() ? Optional.of("products?page=" + (page + 1)) : Optional.empty());
    }

    @GET
    @Path("products/{sku}")
    public Product product(String sku)
    {
        return Product.ALL.stream().filter(one -> one.sku().equals(sku)).findFirst().orElseThrow(NotFoundException::new);
    }

    /** The same on a bad day: the first call for a product is refused, and those of the next minute are answered. */
    @GET
    @Path("busy/products/{sku}")
    public Product busyProduct(String sku)
    {
        var product = this.product(sku);
        var now = Instant.now();
        if (this.refused.merge(sku, now, (last, _) -> last.isBefore(now.minus(PATIENCE)) ? now : last).equals(now))
            throw new ServiceUnavailableException();
        return product;
    }
}
