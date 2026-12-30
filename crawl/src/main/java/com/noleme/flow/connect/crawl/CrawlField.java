package com.noleme.flow.connect.crawl;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.jsoup.select.QueryParser;
import org.jsoup.select.Selector.SelectorParseException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A field of an item, and where it is in a page.
 */
public record CrawlField(
    String name,
    @JsonPropertyDescription("A CSS selector for the field, such as `.price`. In XML, use a tag name such as `price`, or `dc|title` with a namespace. By default, the element itself") Optional<String> select,
    @JsonPropertyDescription("Reads this attribute, such as `href`, instead of the text. Relative links become full addresses") Optional<String> attribute,
    @JsonPropertyDescription("Returns every match as a list, instead of the first one only") @JsonProperty(defaultValue = "false") boolean all,
    @JsonPropertyDescription("Skips items without this field, such as pages that aren't about a product") @JsonProperty(defaultValue = "false") boolean required
) {
    public CrawlField
    {
        select.ifPresent(CrawlField::requireSelector);
    }

    /** The text of the first element that matches. */
    public static CrawlField of(String name, String select)
    {
        return new CrawlField(name, Optional.of(select), Optional.empty(), false, false);
    }

    /** The same, from an attribute rather than the text. */
    public CrawlField from(String attribute)
    {
        return new CrawlField(this.name, this.select, Optional.of(attribute), this.all, this.required);
    }

    /** The same, for the items that have it only. */
    public CrawlField whichIsRequired()
    {
        return new CrawlField(this.name, this.select, this.attribute, this.all, true);
    }

    private Elements in(Element element)
    {
        return this.select.map(element::select).orElseGet(() -> new Elements(element));
    }

    private Object of(Element element)
    {
        var found = this.in(element);
        if (this.all)
            return found.stream().map(this::value).toList();
        return found.isEmpty() ? null : this.value(found.first());
    }

    private String value(Element element)
    {
        return this.attribute.map(name -> List.of("href", "src").contains(name) ? element.absUrl(name) : element.attr(name)).orElseGet(element::text);
    }

    /** None without a field that it needs. */
    static Optional<Map<String, Object>> itemOf(WebPage page, Element element, List<CrawlField> fields)
    {
        if (fields.stream().anyMatch(field -> field.required() && field.in(element).isEmpty()))
            return Optional.empty();
        var item = new LinkedHashMap<String, Object>();
        if (!page.address().isEmpty())
            item.put("address", page.address());
        fields.forEach(field -> item.put(field.name(), field.of(element)));
        return Optional.of(item);
    }

    static void requireSelector(String written)
    {
        try {
            QueryParser.parse(written);
        }
        catch (SelectorParseException | IllegalArgumentException e) {
            throw new IllegalArgumentException(written + " isn't a CSS selector: " + e.getMessage(), e);
        }
    }
}
