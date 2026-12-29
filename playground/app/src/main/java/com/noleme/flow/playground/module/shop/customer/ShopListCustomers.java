package com.noleme.flow.playground.module.shop.customer;

import com.noleme.flow.actor.extractor.Extractor;

import java.util.List;

/**
 * Lists the customers of the shop, with their city and loyalty tier.
 */
public record ShopListCustomers() implements Extractor<List<Customer>>
{
    @Override
    public List<Customer> extract()
    {
        return Customer.all();
    }
}
