package com.noleme.flow.playground.module.shop.billing;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.playground.module.shop.order.Order;

/**
 * Writes the invoice of an order: net amount, VAT, total and due date.
 */
public record ShopWriteInvoice(
    @JsonPropertyDescription("The VAT rate, in percent. Order amounts already include it") @JsonProperty(defaultValue = "20") @Limits(min = 0, max = 100) int vat,
    @JsonPropertyDescription("How many days the customer has to pay") @JsonProperty(defaultValue = "30") @Limits(min = 0) int days
) implements Transformer<Order, Invoice> {
    @Override
    public Invoice transform(Order order)
    {
        return Invoice.of(order, this.vat, this.days);
    }
}
