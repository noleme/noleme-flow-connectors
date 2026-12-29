# Crawling a Website

`noleme-flow-connect-crawl` follows the links of a website, and takes data from its pages.
It relies on [jsoup](https://jsoup.org).

```xml
<dependency>
    <groupId>com.noleme</groupId>
    <artifactId>noleme-flow-connect-crawl</artifactId>
    <version>0.10</version>
</dependency>
```

## Steps

| step | from → to | |
|---|---|---|
| `FlowCrawl.follow(properties, limits, follows)` | an address or a page `→ Generator<WebPage>` | the pages of a site, the nearest ones first, each once |
| `FlowCrawl.read(properties)` | an address or a page `→ WebPage` | one page |
| `FlowCrawl.parse(format, address)` | `InputStream → WebPage` | HTML or XML that comes from elsewhere |
| `FlowCrawl.links(select)` | `WebPage → List<URI>` | where the links of a page lead |
| `FlowCrawl.extract(fields)` | `WebPage → Map<String, Object>` | the fields of a page, with its address |
| `FlowCrawl.extractEach(each, fields)` | `WebPage → List<Map<String, Object>>` | an item for each element that matches, such as the products of a list |

An address is a `URI`, or a text. A `WebPage` holds the `Document` of jsoup, for what these steps don't do.

This flow reads the products of a shop, each on its own page:

```java
static Recipient<Path> products(URI shop, Path target)
{
    var fields = List.of(
        CrawlField.of("sku", ".product .sku").whichIsRequired(),
        CrawlField.of("price", ".product .price"),
        CrawlField.of("photo", ".product img").from("src")
    );
    return Flow.from(() -> shop)
        .stream(FlowCrawl.follow(CrawlProperties.of("price-watch/1.0"), new CrawlLimits(2, 100, 5), link -> link.getPath().startsWith("/products/")))
        .pipe(FlowCrawl.extract(fields)) // a page without a sku stops here
        .accumulate(List::copyOf)
        .pipe(FlowJson.write())
        .join(Flow.from(() -> target), FlowFile.write())
        .collect()
    ;
}
```

A field is found with a CSS selector. Its value is the text of the first element that matches, or one of its attributes.
`href` and `src` become whole addresses.

The same steps read XML, such as a feed. A tag with a namespace is written `dc|date`:

```java
static Recipient<List<Object>> titles(HttpClient client, URI feed)
{
    return Flow.from(() -> feed)
        .open(FlowHttp.get(client))
        .pipe(FlowCrawl.parse(PageFormat.XML, Optional.of(feed)))
        .pipe(FlowCrawl.extractEach("item", List.of(CrawlField.of("title", "title"))))
        .stream(IterableGenerator<Map<String, Object>>::new)
        .pipe(item -> item.get("title"))
        .accumulate(List::copyOf)
        .collect()
    ;
}
```

## Settings

`CrawlProperties.DEFAULT` has the usual ones, and `CrawlProperties.of("my-app/1.0")` only changes the name that the site sees.

| `CrawlProperties` | default | |
|---|---|---|
| `pause` | 0.2 s | between two pages. The site can ask for a longer one |
| `agent` | `noleme-flow` | the user agent |
| `robots` | `true` | respects the `robots.txt` of the site |
| `timeout` | 30 s | for a page, up to its last byte |
| `redirections` | 5 | how many to follow for a page, with `read` |
| `largestPage` | 10 MB | larger ones are left out |

| `CrawlLimits` | default | |
|---|---|---|
| `depth` | 2 | how many links to follow from the first page |
| `pages` | 50 | how many pages to read |
| `failures` | 5 | how many pages in a row can be too slow or fail |

> 💡 On a website that isn't yours, set a `pause` of a second or more, and an `agent` that tells who you are.

A crawl reads one page at a time, whatever the `maxParallelism` of its stream. It stays on the site of the first page, and keeps nothing from one run to the next.

## In a File

The module of [flow files](13-flow-files.md) is [`crawl`](16-all-steps.md#crawl). This is the example above, whose first page is given to each run:

```yaml
connections:
  results: { type: files, config: { path: /data/results } }

steps:
  shop:  { type: flow.input-string, config: { key: shop, example: "https://shop.example.com" } }
  pages: { type: crawl.follow, in: shop, config: { depth: 2, pages: 100, matching: /products/, pause: PT1S, agent: price-watch/1.0 } }
  products:
    type: crawl.extract
    in: pages
    config:
      fields:
        - { name: sku, select: .product .sku, required: true }
        - { name: price, select: .product .price }
        - { name: photo, select: .product img, attribute: src }
  table:  { type: dflib.table-all, in: products }
  csv:    { type: dflib.write-csv, in: table }
  name:   { type: flow.text, config: { text: products.csv } }
  saved:  { type: files.write, in: [csv, name] }
```

The settings of `CrawlLimits` and `CrawlProperties` are among those of the steps. `crawl.links` gives the links of a page as a stream, to choose what to do with each.

From Java, each step is a class, such as `CrawlExtractItem`: see [Steps by Name](01-principles.md#steps-by-name).

## What Can Go Wrong

| | |
|---|---|
| a page is missing, isn't HTML or XML, or is too large | it is left out, and logged |
| the `robots.txt` doesn't allow a page | the same |
| a page is too slow, or the server doesn't answer | the same, up to `failures` pages in a row, then the run fails |
| the first page can't be read | the run fails |
| the `robots.txt` can't be read because the server has an error | the run fails: what the site allows isn't known |
| a page has no element for a field | the field is `null`, or the page is left out if the field is required |
| the site fills its pages with JavaScript | that content isn't seen: look for the API that the pages use |
