package com.noleme.flow.playground.module.shop.order;

import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.commons.FlowJson;

/**
 * Reads an order from JSON.
 */
public record ShopParseOrder() implements Transformer<byte[], Order>
{
    @Override
    public Order transform(byte[] json) throws Exception
    {
        return FlowJson.parseBytes(Order.class).transform(json);
    }
}
