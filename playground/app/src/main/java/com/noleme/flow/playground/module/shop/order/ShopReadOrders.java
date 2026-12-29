package com.noleme.flow.playground.module.shop.order;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.commons.FlowJson;

import java.io.InputStream;

/**
 * Streams the orders of a file, one JSON value per line.
 */
public record ShopReadOrders() implements Transformer<InputStream, Generator<Order>>
{
    @Override
    public Generator<Order> transform(InputStream content) throws Exception
    {
        return FlowJson.values(Order.class).transform(content);
    }
}
