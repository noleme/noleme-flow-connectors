package com.noleme.flow.playground.module.shop.billing;

import com.noleme.flow.actor.extractor.Extractor;

/**
 * Gives made-up exchange rates.
 */
public record ShopGiveRates() implements Extractor<Rates>
{
    @Override
    public Rates extract()
    {
        return Rates.SAMPLE;
    }
}
