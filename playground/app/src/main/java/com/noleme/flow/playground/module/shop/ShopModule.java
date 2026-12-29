package com.noleme.flow.playground.module.shop;

import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.type.NodeType;
import com.noleme.flow.playground.module.shop.billing.ShopConvertOrder;
import com.noleme.flow.playground.module.shop.billing.ShopDiscountOrder;
import com.noleme.flow.playground.module.shop.billing.ShopGiveRates;
import com.noleme.flow.playground.module.shop.billing.ShopWriteInvoice;
import com.noleme.flow.playground.module.shop.customer.ShopListCustomers;
import com.noleme.flow.playground.module.shop.customer.ShopTotalByCustomer;
import com.noleme.flow.playground.module.shop.order.ShopCheckOrders;
import com.noleme.flow.playground.module.shop.order.ShopIsOver;
import com.noleme.flow.playground.module.shop.order.ShopMakeOrders;
import com.noleme.flow.playground.module.shop.order.ShopParseOrder;
import com.noleme.flow.playground.module.shop.order.ShopReadOrders;
import com.noleme.flow.playground.module.shop.order.ShopSaveOrders;
import com.noleme.flow.playground.module.shop.shipping.ShopChooseCarrier;
import com.noleme.flow.playground.module.shop.shipping.ShopShipOrder;

import java.util.List;
import java.util.Optional;

/**
 * The rules of an application, as steps: when an order is valid, what a loyal customer pays, or who delivers a parcel. The shop is made up,
 * and its amounts are in cents.
 */
public record ShopModule() implements FlowModule<None>
{
    @Override
    public ModuleName name()
    {
        return ModuleName.of(ModuleName.NOLEME, "shop");
    }

    @Override
    public String description()
    {
        return """
            Business steps for a made-up online shop. It shows what a module of your own application can look like.

            - **Orders**: make or read orders, then separate the valid ones
            - **Customers**: list customers, and total their orders
            - **Billing**: convert currencies, apply loyalty discounts and write invoices
            - **Shipping**: choose a carrier and ship

            Amounts are in cents.""";
    }

    @Override
    public Optional<Pictogram> pictogram()
    {
        return Optional.of(new Pictogram("M5 8h14l1 13H4zM8.5 11V6.5a3.5 3.5 0 0 1 7 0V11"));
    }

    @Override
    public Class<None> needs()
    {
        return None.class;
    }

    @Override
    public List<NodeType<None, ?>> types()
    {
        return List.of(
            NodeType.of("make-orders", "Streams a given number of made-up orders", ShopMakeOrders.class),
            NodeType.of("read-orders", "Streams the orders of a file, one JSON value per line", ShopReadOrders.class),
            NodeType.of("parse-order", "Reads an order from JSON", ShopParseOrder.class),
            NodeType.of("check-orders", "Separates the valid orders from the others, and tells why each one is rejected", ShopCheckOrders.class),
            NodeType.of("is-over", "Tells whether an order is over a given amount", ShopIsOver.class),
            NodeType.of("save-orders", "Logs how many orders it would save, and gives that number", ShopSaveOrders.class),
            NodeType.of("customers", "Lists the customers of the shop, with their city and loyalty tier", ShopListCustomers.class),
            NodeType.of("total-by-customer", "Adds up the orders of each customer", ShopTotalByCustomer.class),
            NodeType.of("rates", "Gives made-up exchange rates", ShopGiveRates.class),
            NodeType.of("convert", "Converts the amount of an order into another currency", ShopConvertOrder.class, "order", "rates"),
            NodeType.of("discount", "Lowers the amount of an order according to the customer's loyalty tier", ShopDiscountOrder.class, "order", "customers"),
            NodeType.of("invoice", "Writes the invoice of an order: net amount, VAT, total and due date", ShopWriteInvoice.class),
            NodeType.of("choose-carrier", "Separates the orders that go by courier from those that go by post", ShopChooseCarrier.class),
            NodeType.of("ship", "Ships an order, and tells when it arrives. Fails for the customer farid by courier: only the post goes there", ShopShipOrder.class)
        );
    }
}
