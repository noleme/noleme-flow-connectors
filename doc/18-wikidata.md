# Wikidata

`noleme-flow-connect-wikidata` reads [Wikidata](https://www.wikidata.org), the free knowledge base that Wikipedia uses. The most common questions don't need a query language.

```xml
<dependency>
    <groupId>com.noleme</groupId>
    <artifactId>noleme-flow-connect-wikidata</artifactId>
    <version>0.10</version>
</dependency>
```

A `Wikidata` is a client, which any number of flows can share. Close it when you no longer need it:

```java
static Wikidata open()
{
    return new Wikidata(WikidataProperties.of("en", "city-report/1.0 (https://example.org)"));
}
```

The first argument is the language of the names. The second one says who is asking: Wikimedia wants the name of your application, and a way to contact you.

## Steps

| step | from → to | |
|---|---|---|
| `FlowWikidata.search(wikidata, among, first)` | `String → List<Map<String, Object>>` | finds items or properties by their name, the best matches first |
| `FlowWikidata.find(wikidata, filter, columns, sort, first)` | `→ List<Map<String, Object>>` | finds the items that match, with a column for each property |
| `FlowWikidata.read(wikidata, columns)` | `Collection<String> → List<Map<String, Object>>` | reads the properties of items, from their ids |
| `FlowWikidata.links(wikidata, trail)` | `Collection<String> → List<Map<String, Object>>` | follows the links from items to others, then theirs |
| `FlowWikidata.query(wikidata, sparql)` | `→ List<Map<String, Object>>` | runs a query in [SPARQL](https://www.wikidata.org/wiki/Wikidata:SPARQL_tutorial) |

Everything in Wikidata has an id: `Q` is for items, such as `Q90` for Paris, and `P` for properties, such as `P1082` for the population.
`search` gives them, and so does the address of a page of Wikidata.

```java
static Recipient<List<Map<String, Object>>> largestCities(Wikidata wikidata)
{
    var cities = WikidataFilter.ofKind("Q515").where("P17", "Q38"); // a city, whose country is Italy
    var columns = List.of(new WikidataColumn("population", "P1082", false), new WikidataColumn("place", "P625", false));

    return Flow.from(FlowWikidata.find(wikidata, cities, columns, Optional.of("population desc"), 10)).collect();
}
```

* Each row has the `id`, the `name` and the `description` of an item, then the columns. When a value is itself an item, you get its name.
* `/` goes through another item: `P19/P625` is the location of the place of birth.
* A property can have several values. A column has one of them, or all of them as a list if its last argument is `true`.
* What has ended, such as a former country, is left out unless `former` is set.

`links` gives a row for each link, with the ids and the names of both sides. This flow finds who influenced someone (`P737`) or taught them (`P1066`), then the same for those:

```java
static Recipient<List<Map<String, Object>>> influences(Wikidata wikidata, String person)
{
    return Flow.from(() -> person)
        .pipe(FlowWikidata.search(wikidata, Among.ITEMS, 1))
        .pipe(found -> found.stream().map(item -> item.get("id").toString()).toList())
        .pipe(FlowWikidata.links(wikidata, WikidataTrail.of("P737", "P1066").withDepth(2)))
        .collect()
    ;
}
```

## Settings

`WikidataProperties.DEFAULT` has the usual ones:

| `WikidataProperties` | default | |
|---|---|---|
| `language` | `en` | of names and descriptions. Those that don't exist in it are in English |
| `agent` | this library | who asks |
| `queries`, `search` | Wikidata's | the addresses to ask, for another server with the same data |
| `timeout` | 65 s | for an answer. Wikidata stops a query after 60 seconds |
| `attempts` | 4 | how many times to ask when Wikidata is too busy |
| `pause`, `longestPause` | 5 s, 1 min | how long to wait before asking again if Wikidata doesn't say, and the longest wait to accept if it does |
| `itemsPerQuery` | 1,000 | how many items a query is about. More are read in several queries |
| `matches` | 50 | how many matches to compare when searching for an item |
| `largestAnswer` | 50 MB | larger ones fail |
| `imageWidth` | 120 | the width of the pictures of `links`, in pixels |
| `longestReason` | 300 | how much to show of the reason when a query is refused |

## In a File

The module of [flow files](13-flow-files.md) is [`wikidata`](16-all-steps.md#wikidata). This flow finds the largest cities of a country, whose id is given to each run:

```yaml
connections:
  wikidata: { type: wikidata, config: { language: en, agent: "city-report/1.0 (https://example.org)" } }

steps:
  country: { type: flow.input-string, config: { key: country, default: Q38, description: "Its id on Wikidata: Q38 is Italy" } }
  cities:
    type: wikidata.find
    config:
      is: [Q515]
      where: [{ property: P17, value: "${country}" }]
      properties:
        - { name: population, property: P1082 }
        - { name: place, property: P625 }
      sort: population desc
      first: 10
  table:   { type: dflib.table, in: cities }
  result:  { type: flow.collect, in: table, config: { name: cities } }
```

* A [`wikidata` connection](16-all-steps.md#connections-of-wikidata) has the settings of `WikidataProperties`. An empty one is enough to try.
* `wikidata.read` and `wikidata.links` take ids, or the items that another step gave, such as `wikidata.search`.
* [The playground](15-playground-steps.md#wikidata) draws the result as a map or as a network.

From Java, the connection is `WikidataProperties`, and each step is a class, such as `WikidataFindItems`: see [Steps by Name](01-principles.md#steps-by-name).

## What Can Go Wrong

| | |
|---|---|
| Wikidata is too busy | it is asked again after the pause that it requests, up to `attempts` times, then the run fails |
| a query takes more than 60 seconds | the run fails: ask for fewer items, or a kind with fewer of them |
| an id is malformed | the step is refused before anything is asked |
| an id doesn't exist | its row only has the id |
| a scholarly article isn't found | they are in [a service of their own](https://query-scholarly-next.wikidata.org): set `queries` to its address |
