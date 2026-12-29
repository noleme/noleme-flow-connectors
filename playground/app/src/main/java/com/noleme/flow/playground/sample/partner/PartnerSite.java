package com.noleme.flow.playground.sample.partner;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.stream.Collectors;

/** The pages of that partner, for the sample flows to crawl: a page links to shelves, and a shelf to products. */
@Path("partner/shop")
public class PartnerSite
{
    @GET
    @Produces("text/html;charset=UTF-8")
    public String home()
    {
        var shelves = Product.ALL.stream().map(PartnerSite::shelfOf).distinct().map(shelf -> "<li><a href=\"shelves/" + shelf + "\">" + shelf + "</a></li>").collect(Collectors.joining());
        return page("Partner", "<ul>" + shelves + "</ul><p><a href=\"feed.xml\">All of it, as XML</a>. <a href=\"https://example.com/about\">About us</a></p>");
    }

    @GET
    @Path("shelves/{shelf}")
    @Produces("text/html;charset=UTF-8")
    public String shelf(String shelf)
    {
        var products = Product.ALL.stream().filter(product -> shelfOf(product).equals(shelf)).toList();
        if (products.isEmpty())
            throw new NotFoundException();
        return page(shelf, "<ul>" + products.stream().map(product -> "<li><a href=\"../products/" + product.sku() + "\">" + product.name() + "</a></li>").collect(Collectors.joining()) + "</ul><p><a href=\"..\">Home</a></p>");
    }

    @GET
    @Path("products/{sku}")
    @Produces("text/html;charset=UTF-8")
    public String product(String sku)
    {
        var product = Product.ALL.stream().filter(one -> one.sku().equals(sku)).findFirst().orElseThrow(NotFoundException::new);
        return page(product.name(), "<article class=\"product\"><h1>" + product.name() + "</h1><p class=\"sku\">" + sku + "</p><p class=\"price\">" + price(product) + "</p></article><p><a href=\"../shelves/" + shelfOf(product) + "\">Others</a></p>");
    }

    @GET
    @Path("feed.xml")
    @Produces("application/xml")
    public String feed()
    {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><products>" + each(Product.ALL) + "</products>";
    }

    private static String each(Collection<Product> products)
    {
        return products.stream().map(product -> "<product sku=\"" + product.sku() + "\"><name>" + product.name() + "</name><price currency=\"EUR\">" + price(product) + "</price></product>").collect(Collectors.joining());
    }

    /** Hammer, for the Hammer mk 2. */
    private static String shelfOf(Product product)
    {
        return product.name().split(" ")[0];
    }

    /** What anyone pays there: from 10% less to 10% more than what the API tells the shop. */
    private static BigDecimal price(Product product)
    {
        long percent = 90 + 5 * Math.floorMod(product.sku().hashCode(), 5);
        return BigDecimal.valueOf(product.price() * percent / 100, 2);
    }

    private static String page(String title, String body)
    {
        return "<!DOCTYPE html><html lang=\"en\"><head><title>" + title + "</title></head><body>" + body + "</body></html>";
    }
}
