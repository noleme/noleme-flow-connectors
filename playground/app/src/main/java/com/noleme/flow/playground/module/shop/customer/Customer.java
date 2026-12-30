package com.noleme.flow.playground.module.shop.customer;

import java.util.List;
import java.util.Optional;

public record Customer(String name, String city, Tier tier)
{
    private static final List<Customer> ALL = List.of(
        new Customer("ada", "Rennes", Tier.GOLD),
        new Customer("bob", "Lille", Tier.NEW),
        new Customer("chloe", "Lyon", Tier.SILVER),
        new Customer("dimitri", "Nantes", Tier.NEW),
        new Customer("emma", "Paris", Tier.GOLD),
        new Customer("farid", "Ouessant", Tier.SILVER)
    );

    /** Those of the shop. */
    public static List<Customer> all()
    {
        return ALL;
    }

    public static Optional<Customer> named(List<Customer> customers, String name)
    {
        return customers.stream()
            .filter(one -> one.name().equals(name))
            .findFirst()
        ;
    }

    /** How loyal they are. */
    public enum Tier { NEW, SILVER, GOLD }
}
