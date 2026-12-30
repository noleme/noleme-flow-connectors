package com.noleme.flow.playground.sample.demo;

import java.util.List;
import java.util.stream.IntStream;

/**
 * What the partner of the shop sells.
 *
 * @param price in cents
 */
record Product(String sku, String name, long price)
{
    private static final List<String> THINGS = List.of("Hammer", "Saw", "Drill", "Lamp", "Rake", "Shovel", "Ladder", "Bucket", "Brush", "Wrench");
    static final List<Product> ALL = IntStream.range(0, 25)
        .mapToObj(i -> new Product("SKU-" + (100 + i), THINGS.get(i % THINGS.size()) + (i < THINGS.size() ? "" : " mk " + (i / THINGS.size() + 1)), 1_050 + i * 350L))
        .toList()
    ;

    /** Hammer, for the Hammer mk 2. */
    String kind()
    {
        return kind(this.name);
    }

    static String kind(String name)
    {
        return name.split(" ")[0];
    }
}
