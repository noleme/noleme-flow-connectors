package com.noleme.flow.playground.module.shop.shipping;

/** Who takes a parcel to a customer. */
public enum Carrier
{
    COURIER(1), POST(4);

    private final int days;

    Carrier(int days)
    {
        this.days = days;
    }

    public int days()
    {
        return this.days;
    }
}
