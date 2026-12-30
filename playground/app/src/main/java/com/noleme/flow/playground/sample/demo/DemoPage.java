package com.noleme.flow.playground.sample.demo;

import com.noleme.flow.playground.engine.flow.Flows;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** The page of the made-up shop: what the samples do, and what came of it. Its chat takes what the webhook of a real one does. */
@OnlyWithDemo
@Path("demo")
public class DemoPage
{
    private final Received received;
    private final ShopDatabase database;
    private final ShopStore store;
    private final Flows flows;
    private final String page;

    private static final String HTML = "text/html;charset=UTF-8";
    private static final int LONGEST = 2_000;
    private static final int SHOWN = 30;
    /* How the page names a flow in a link */
    private static final Pattern FLOW = Pattern.compile("(?<=\")flow:([a-z0-9-]+)");

    /** Whatever else is sent with it is left out. */
    public record Said(String text) {}

    DemoPage(Received received, ShopDatabase database, ShopStore store, Flows flows)
    {
        this.received = received;
        this.database = database;
        this.store = store;
        this.flows = flows;
        try (var content = DemoPage.class.getResourceAsStream("/demo/page.html")) {
            this.page = new String(content.readAllBytes(), StandardCharsets.UTF_8);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @GET
    @Produces(HTML)
    public String page()
    {
        return FLOW.matcher(this.page).replaceAll(flow -> Matcher.quoteReplacement(this.addressOf(flow.group(1)))).replace("{now}", this.now());
    }

    /** The part of the page that changes, which it asks for again and again. */
    @GET
    @Path("now")
    @Produces(HTML)
    public String now()
    {
        return "<div class=\"two\">"
            + card("chat", "The team's chat", this.received.messages(), "All quiet. <a href=\"" + this.addressOf("take-order") + "\">Take an order</a> to break the silence.", said ->
                "<li><span class=\"channel\">#" + said.channel() + "</span> " + time(said.at().toString()) + "<p>" + Html.escaped(said.text()) + "</p></li>")
            + card("orders", "The latest orders", this.database.latestOrders(SHOWN), "No orders yet. <a href=\"" + this.addressOf("load-orders") + "\">Load those of a day</a>.", order ->
                "<li><b>" + Html.escaped(order.customer()) + "</b> " + order.at().map(DemoPage::time).orElse("") + "<span class=\"amount\">" + order.amount() + " " + Html.escaped(order.currency()) + "</span></li>")
            + card("files", "The latest files", this.store.latest(SHOWN), "No files yet. <a href=\"" + this.addressOf("sales-report") + "\">Report the sales</a> to write one.", file ->
                "<li><a href=\"/demo/store/" + Html.escaped(addressOf(file)) + "\">" + Html.escaped(file.path()) + "</a> " + time(file.at().toString()) + "</li>")
            + card("offers", "Prices sent to the partner", List.copyOf(this.received.offers()), "No prices yet. Run the blueprint <a href=\"/w/demo\">A database into an API</a>.", offer ->
                "<li><b>" + offer.product().name() + "</b> " + time(offer.at().toString()) + "<span class=\"amount\">" + BigDecimal.valueOf(offer.price(), 2) + " EUR</span></li>")
            + "</div>" + this.catalog()
        ;
    }

    @POST
    @Path("chat/{channel:[a-z0-9-]{1,30}}")
    public Map<String, Boolean> say(String channel, Said said)
    {
        if (said == null || said.text() == null || said.text().isBlank() || said.text().length() > LONGEST)
            throw new BadRequestException("a message is {\"text\": \"...\"}, with " + LONGEST + " characters at most");
        this.received.say(channel, said.text());
        return Map.of("ok", true);
    }

    private String catalog()
    {
        var products = this.database.products();
        var known = products.stream().map(ShopDatabase.Priced::sku).collect(Collectors.toSet());
        var others = Product.ALL.stream().filter(product -> !known.contains(product.sku())).map(product -> tile(product.sku(), product.name(), "")).collect(Collectors.joining());
        return "<section class=\"card\" id=\"catalog\"><h2>The catalog</h2><p class=\"about\">To order something, give its SKU to <a href=\"" + this.addressOf("take-order") + "\">Take an order</a>.</p><ul class=\"catalog\">"
            + products.stream()
                .map(product -> tile(product.sku(), product.name(), "<span class=\"price\">" + product.price() + " €" + product.before().map(before -> " <s>" + before + "</s>").orElse("") + "</span>"))
                .collect(Collectors.joining())
            + "</ul>"
            + (others.isEmpty() ? "" : "<h3>From the partner, once you <a href=\"" + this.addressOf("refresh-prices") + "\">refresh the prices</a></h3><ul class=\"catalog\">" + others + "</ul>")
            + "</section>"
        ;
    }

    private static String tile(String sku, String name, String price)
    {
        return "<li><svg aria-hidden=\"true\"><use href=\"#" + Html.escaped(Product.kind(name)) + "\"/></svg><span><code>" + Html.escaped(sku) + "</code> " + Html.escaped(name) + price + "</span></li>";
    }

    private static <T> String card(String id, String title, List<T> all, String empty, Function<T, String> line)
    {
        return "<article class=\"card\" id=\"" + id + "\"><h2>" + title + "</h2>"
            + (all.isEmpty() ? "<p class=\"empty\">" + empty + "</p>" : all.stream().map(line).collect(Collectors.joining("", "<ul class=\"latest\" tabindex=\"0\" aria-label=\"" + title + "\">", "</ul>")))
            + "</article>"
        ;
    }

    private static String time(String at)
    {
        return "<time datetime=\"" + at + "\">" + at + "</time>";
    }

    private static String addressOf(ShopStore.Stored file)
    {
        return URLEncoder.encode(file.path(), StandardCharsets.UTF_8).replace("+", "%20").replace("%2F", "/");
    }

    /* Someone may have deleted it, or given its name to one of theirs */
    private String addressOf(String flow)
    {
        return this.flows.named(flow).filter(one -> one.workspace().equals("demo")).map(one -> "/flows/" + one.id()).orElse("/w/demo/flows");
    }
}
