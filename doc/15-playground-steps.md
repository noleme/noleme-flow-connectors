# Playground: Steps & Settings

This page explains what to write in the steps of a flow, in [the playground](14-playground.md). There is also a list of [all the steps](16-all-steps.md), with their settings.
Except for charts, all of it works in any application that runs [flow files](13-flow-files.md).

## Using Inputs in Settings

An input is a step, and any setting can use its value with `${key}`:

```yaml
steps:
  day:
    type: flow.input-date
    config: { key: day }

  most:
    type: flow.input-number
    config: { key: most, default: 10, min: 1, max: 100 }

  target:
    type: s3.at
    config: { bucket: exports, key: "products/${day}.jsonl.gz" }

  largest:
    type: dflib.query
    in: towns
    config: { sort: population desc, first: "${most}" }
```

Alone, `${most}` is the value itself, such as a number or a list. Inside a text, it's written as text. In the graph, a dotted line links the input to the setting.

* An input with a `default` can be left empty. An `example` is only a hint in the form.
* To write `${most}` literally, double the dollar sign: `$${most}`.
* The connection of a step, its `maxParallelism` and the settings of connections can't use inputs.

There are inputs for a line of text (`flow.input-string`), a longer text (`flow.input-text`), numbers, dates, choices, yes or no (`flow.input-boolean`), lists, and any value in JSON (`flow.input-json`).
A yes or no is a box to tick, and is `false` unless its `default` says otherwise. It can also decide whether the next steps run. Here, nothing is saved until you tick *save*:

```yaml
save: { type: flow.input-boolean, config: { key: save } }
kept: { type: flow.interrupt-if, in: [ report, save ], config: { when: false } }
file: { type: s3.write, in: [ kept, target ], connection: store }
```

For a fixed value, use `flow.text`, `flow.number`, `flow.date` or `flow.list` instead.

> 💡 In SQL, `${name}` is always a value, whatever someone types: it can't change the query, nor be the name of a table. See [SQL databases](05-jdbc.md#in-a-file).

The expressions of tables and the paths of web addresses are safe too:

* In `dflib` steps, write a text between quotes, as in `customer = '${name}'`, and the name of a column between backticks, as in `` `${column}` desc ``. A number needs neither.
* In `http` steps, a value is encoded, so `orders?note=${note}` works with spaces and `&`. It stays one part of the path, even if it has a `/`. A value that would lead to another address is refused: an empty one, `.` or `..`. Alone, as in `path: "${path}"`, it's the whole path.

### Variables

A setting can also use a few values that nobody has to give, because the run knows them:

| | |
|---|---|
| `${now.date}` | the date of the run, such as `2026-12-28` |
| `${now.time}` | its time, such as `08-30-00`: without colons, so that the name of a file can have it |
| `${now.instant}` | both of them in UTC, as an API takes them, such as `2026-12-28T07:30:00Z` |
| `${flow.uid}` | the id of the flow, which never changes |
| `${flow.name}` | the name that other flows use it by. A flow has none until you save it |
| `${flow.title}` | the title of the flow |
| `${run.uid}` | the id of the run, which no other run has |
| `${run.started-at}` | when the run really started, in UTC |

```yaml
target:
  type: s3.at
  config: { bucket: exports, key: "${flow.name}/${now.date}_${now.time}.jsonl.gz" }
```

In the playground, they are in the `${ }` menu next to a setting, after the inputs.

* The date and the time are the same for the whole run, however long it takes. For a scheduled run, they are the ones it was due at, in the time zone of its schedule, even if it starts later: `${run.started-at}` tells when it did.
* Two runs can have the same `${now.time}`, such as two calls of an API in the same second. Put `${run.uid}` in the name of a file that no other run may replace.
* When a flow is a step of another, `flow.*` is about the one that you run.
* An input can't have the name of a variable, nor use one in its settings.

The modules that you add [can have variables too](13-flow-files.md#your-own-variables).

## Streams

Some steps start a stream: the values go through the next steps one by one, several at a time if you want, and one can fail without stopping the others.

Other steps gather a stream again: `flow.all` as a list, `flow.collect-all` as a result, `dflib.table-all` as a table, and `flow.per-period` as one list per hour or per day.

A period comes out once it is over, which is only known when an item of a later period arrives. With a Kafka topic, time also passes when no record arrives, so the last period comes out too, shortly after its end.
With `flow.timed`, time only comes from the items, so the last period waits for a later item.

These steps decide which values continue:

| Step | What it does |
|---|---|
| `flow.interrupt-if` | stops the values for which another step gives `true` |
| `flow.or` | continues with the first of two values that wasn't stopped |
| `flow.or-else` | continues with a fixed value when the first one was stopped |

## When a Step Fails

By default, a failure stops the run. Three options change that for a step:

```yaml
page:
  type: http.get-each
  in: name
  nonFatal: true
  onError:
    gone: { matching: returned 404 }
  with:
    resilience.retry: { attempts: 5 }
    resilience.limit: { after: PT10S }
```

* `nonFatal: true` skips the values that fail. The results list them, with the reason.
* `onError` gives them to other steps, here to those that have `in: page.gone`. In the graph, each of its outputs is a frame around the step, with a red port. A frame can take all the failures, only those with a type of exception or a text, or only those of the values for which another step gives `true`. Link that step to the port on the left of the frame. A failure goes to the first that takes it, and `nonFatal` is for the others: see [Flow Files](13-flow-files.md#when-a-step-fails).
* `with` calls the step through a wrapper of the [`resilience`](12-resilience.md) module. The time limit applies to each attempt, whatever the order in the file.

Steps that start or gather a stream, slices, and flows used as steps can't have wrappers nor `onError`.

## Joining Values

| Step | Takes | Gives |
|---|---|---|
| `flow.join` | two lists | one list, matched by key, by position or not at all |
| `flow.enrich` | an item and a list | the item, with the fields of the matching one |
| `flow.pair` | two values | an item with both, under the names you choose |
| `flow.merge` | two items | one item with the fields of both |
| `flow.join-streams` | two streams | the items with the same key that are close in time |
| `dflib.join` | two tables | one table, as in SQL, or by position with `ZIP` |

To join two streams that have no time, gather each of them with `flow.all` first.

## Working on Tables

`dflib.query` does the most common operations in a single step. All of them are optional, and they always happen in this order: filter, compute, group, sort, limit.

```yaml
months:
  type: dflib.query
  in: days
  config:
    where: year(date(day)) >= 2024
    columns: substr(day, 0, 7) as month, castAsDouble(rate) as rate
    by: [month]
    values: month, count() as days, avg(double(rate)) as rate
    sort: month desc
    first: 12
```

For a different order, chain two of them. Each operation is also a step of its own, such as `dflib.where`, which helps when you want to look at what comes in between.

Give the type of the columns that aren't text, as in `long(amount)` or `date(day)`.

Some APIs accept several values in one call. Give a table to `http.get-each`, and `{lat}` in its path is replaced with the values of that column in all the rows, as in `48.11,48.63`.
If the answer is in the same order, `dflib.join` with `ZIP` puts it next to the table. The sample `weather-of-the-towns` does this.

## Charts

The steps of the `chart` module turn a table into a chart. Follow them with `flow.collect` to see it in the results:

```yaml
bars:
  type: chart.bar
  in: by-customer
  config: { title: Best customers of the day, y: [spent], unit: € }

best: { type: flow.collect, in: bars, config: { name: best } }
```

![A bar chart, opened from the results](images/playground/chart.webp)

No setting is required: a chart looks for the columns with dates, names and numbers by itself. If it can't find any, the step fails and lists the columns of the table.

Hover over a chart to read its values, or choose *Table* to see the numbers behind it.

### Bars

`chart.bar` compares amounts. Bars can be side by side, `stacked`, or show the `share` of each part:

```yaml
sources:
  type: chart.bar
  in: by-day
  config: { title: "Electricity by source, each day", y: [nuclear, wind, solar, hydro, gas], share: true }
```

![Stacked bars, in percentages](images/playground/chart-bar.webp)

### Lines

`chart.line` shows how numbers change over time. With `stacked`, areas also show the total:

```yaml
one-day:
  type: chart.line
  in: by-hour
  config: { x: hour, y: [nuclear, wind, solar, hydro, gas], stacked: true, unit: GW }
```

![Stacked areas over a day](images/playground/chart-line.webp)

### Scatter Plots

`chart.scatter` draws a dot for each row, to compare two numbers. `color` and `size` can show a third and a fourth one:

```yaml
wind-and-gas:
  type: chart.scatter
  in: by-hour
  config: { x: wind, y: gas, color: used, shades: ORANGE }
```

![A scatter plot, with a color scale](images/playground/chart-scatter.webp)

### Distributions

`chart.distribution` counts how many rows fall in each range of a number. Use `step` to set the width of the ranges, or `by` to draw one box plot per group:

```yaml
how-much:
  type: chart.distribution
  in: power
  config: { x: used, unit: GW }
```

![A histogram](images/playground/chart-distribution.webp)

### Heat Maps

`chart.heatmap` draws a cell for each pair of values, with a shade for the number:

```yaml
habits:
  type: chart.heatmap
  in: by-hour
  config: { x: hour, y: day, color: used, shades: ORANGE, unit: GW }
```

![A heat map of two weeks, hour by hour](images/playground/chart-heatmap.webp)

### Numbers

`chart.number` shows the numbers of the first row in large type:

```yaml
now:
  type: chart.number
  in: latest
  config: { title: Right now, y: [used, nuclear, wind, hydro], unit: GW }
```

![Four large numbers](images/playground/chart-number.webp)

### Maps

`chart.map` places each row on a map. It finds the columns named `lat` and `lon`, or similar:

```yaml
weather-map:
  type: chart.map
  in: weather
  config: { name: "{town} {temperature} °C", pictogram: "{sky}", color: temperature, shades: ORANGE }
```

![The weather of French cities on a map](images/playground/chart-map.webp)

* `name` is the label next to each place. It can combine columns, as here.
* `pictogram` is a name such as `bike`, `pin` or `home`, or an emoji. `"{sky}"` takes it from a column.

There is a kind of map for each kind of table:

| Your table has | Step | What it draws |
|---|---|---|
| places | `chart.map` | a pin for each, with a name |
| places and an amount | `chart.map-bubbles` | a circle for each, larger for more |
| many places | `chart.map-density` | hexagons, shaded by how many places they have |
| countries or French departments | `chart.map-areas` | each of them, shaded by a number |
| a start and an end | `chart.map-links` | a line between the two |
| positions, one after the other | `chart.map-path` | the way between them |

#### Bubbles

```yaml
largest:
  type: chart.map-bubbles
  in: cities
  config: { title: The largest cities, size: population, name: "{name}" }
```

![The largest cities of Europe, as circles](images/playground/chart-map-bubbles.webp)

The area of a circle follows the number. Rows without a number above 0 are left out.

#### Density

```yaml
around:
  type: chart.map-density
  in: bikes
  config: { title: Bikes per station, value: bikes, shades: GREEN }
```

![The shared bikes of Paris, in hexagons](images/playground/chart-map-density.webp)

Without `value`, the shades show how many rows each hexagon has. All the rows count, however many there are. The hexagons keep their size on the map when you zoom in.

#### Countries and Departments

```yaml
world:
  type: chart.map-areas
  in: countries
  config: { title: "Life expectancy, in years", color: years, shades: GREEN }
```

![The countries of the world, shaded by life expectancy](images/playground/chart-map-areas.webp)

* The borders are built in: the table only needs a column with the code or the name of each area. For countries, that's `FR`, `FRA` or `France`, in English. For departments, it's `35` or `Ille-et-Vilaine`.
* For departments, set `borders: FRENCH_DEPARTMENTS`.
* Use one row per area. If there are several, group them first with `dflib.query`.
* An area without a row stays gray. If a name isn't recognized, a note under the map says which one.
* If a few areas have much larger numbers than the others, such as the population of countries, set `scale: LOG`. Otherwise, most areas look the same. `chart.map-density` has it too.

The borders come from [Natural Earth](https://www.naturalearthdata.com), which draws them by who controls the land. Some of them are disputed.

#### Links

```yaml
lives:
  type: chart.map-links
  in: people
  config:
    title: Where they were born, and where they died
    fromLatitude: birth.latitude
    fromLongitude: birth.longitude
    toLatitude: death.latitude
    toLongitude: death.longitude
```

![Where writers with a Nobel prize were born and died](images/playground/chart-map-links.webp)

* The columns are found by themselves if they are called `from_lat`, `from_lon`, `to_lat` and `to_lon`, or similar.
* `size` is a number that makes a line wider, such as the passengers of a flight. By default, it's the first number that isn't a location.
* Only the first 500 rows are drawn.

#### Paths

```yaml
storms:
  type: chart.map-path
  in: positions
  config: { title: The storms of the year, color: storm }
```

![The way of each storm in the Pacific](images/playground/chart-map-path.webp)

* The line follows the order of the rows: sort them by time first. It goes from the ring to the dot.
* `color` draws one line for each value of a column, such as the name of a storm.

*Pictures: electricity data from [éCO2mix](https://odre.opendatasoft.com/explore/dataset/eco2mix-national-tr/) by RTE, weather from [Open-Meteo](https://open-meteo.com), bikes from [Vélib' Métropole](https://www.velib-metropole.fr/donnees-open-data-gbfs-du-service-velib-metropole), cities, countries and people from [Wikidata](https://www.wikidata.org), storms from [IBTrACS](https://www.ncei.noaa.gov/products/international-best-track-archive) by NOAA, maps © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors.*

### Networks

`chart.network` draws each row as a link between two things. It finds the columns named `from` and `to`, or `source` and `target`:

```yaml
influences:
  type: chart.network
  in: links
  config: { title: Who influenced whom, layout: LEVELS }
```

![Who influenced and taught Aristotle, and who influenced and taught them](images/playground/chart-network.webp)

* Something with many links is a larger dot. An arrow leads to `to`, and a line with two arrows has links both ways.
* When `from` and `to` are ids, the names come from `from_name` and `to_name`. To use other columns, set `fromName` and `toName`.
* `link` is the column that tells what each link is. Its three most frequent values get a color. Two things with several kinds of links have a line for each.
* Pictures come from `from_image` and `to_image`, if the table has them. To use other columns, set `fromImage` and `toImage`. They are addresses in `https`, which your browser loads.
* `layout` sets how the network is first drawn.

Above the network, you can choose how to look at it:

* *Free* places linked things close to each other. It suits large networks. Drag a dot to move it.
* *Levels* goes from left to right, along the arrows. It suits influences, families, or anything with a direction.
* *Circles* puts one thing in the middle: what is one link away from it is on the first circle, and so on. Click a dot to put it in the middle.
* Click a kind of link to hide it, or to show it again.
* *Pictures* replaces the pictures with dots.

Point at a dot to only see its links. When there are many, zoom in to see all the names and larger pictures. Only the first 500 links are drawn.

### Useful Settings

* `color`, for bars and lines, is for a table with one row per month **and** shop, for example. For a table with one column per shop, list the columns in `y` instead.
* `color`, for scatter plots and maps, shows numbers as shades. For anything else, the three most frequent values get a color.
* `apart` draws one small chart per column or per color. Use it when the units differ, since a chart only has one scale.
* `levels` draws reference lines, as in `levels: [{ at: 6000, name: target }]`.
* `tooltip` is the text shown on hover, in Markdown, as in `"**{shop}**: {sales} €"`.
* `tooltipImages` shows the images of the tooltip, as in `"![{name}]({photo})"`. `BLOCK` puts each one on a line of its own, and `LEFT` puts it on the left, with the text around it. Each one is loaded from its own site, by the browser of whoever points at the chart. Their addresses must be in `https`.
* `shades` sets the base color of a chart that has only one: `BLUE`, `ORANGE`, `GREEN`, `PINK`, `VIOLET` or `RED`.

Rows are drawn in the order of the table, except for dates and numbers, which are sorted. Use `dflib.query` to sort names, or to keep the largest ones.

A chart keeps up to 5,000 rows, and 200 bars. It says so when some are left out. `chart.distribution` and `chart.map-density` use all the rows.

## Wikidata

[Wikidata](https://www.wikidata.org) is a free knowledge base that anyone can use, with people, places, works and organizations. The steps of `wikidata` read it without a query language:

| Step | What it does |
|---|---|
| `wikidata.search` | finds items by their name, the best known first, or properties with `among: PROPERTIES` |
| `wikidata.find` | finds the items that match, with a column for each property |
| `wikidata.read` | reads the properties of items, from their ids |
| `wikidata.links` | follows the links from an item to others, then theirs |
| `wikidata.query` | runs a query in [SPARQL](https://www.wikidata.org/wiki/Wikidata:SPARQL_tutorial) |

Everything there has an id. `Q` is for items, such as `Q90` for Paris, and `P` for properties, such as `P1082` for the population. `wikidata.search` gives them, and so does the address of a page of Wikidata.

These are the ten largest cities of Italy, with their location:

```yaml
cities:
  type: wikidata.find
  connection: wikidata
  config:
    is: [Q515]                                 # a city
    where: [{ property: P17, value: Q38 }]     # whose country is Italy
    properties:
      - { name: population, property: P1082 }
      - { name: place, property: P625 }
    sort: population desc
    first: 10

table: { type: dflib.table, in: cities }
```

* Each row has the `id`, the `name` and the `description` of an item, then your columns. When a value is itself an item, you get its name.
* `/` goes through another item: `P19/P625` is the location of the place of birth.
* A property can have several values, such as the occupations of a person. You get one of them, or all of them as a list with `all: true`.
* A place has a `latitude` and a `longitude`: use `place.latitude` in `chart.map`.
* What has ended, such as a former country, is left out unless you set `former: true`.

To draw a network, follow links from an item. This one shows who influenced a person (`P737`) or taught them (`P1066`), then the same for those:

```yaml
found:      { type: wikidata.search, connection: wikidata, in: person, config: { first: 1 } }
influences: { type: wikidata.links, connection: wikidata, in: found, config: { properties: [P737, P1066], depth: 2, images: true } }
table:      { type: dflib.table, in: influences }
network:    { type: chart.network, in: table }
```

With `backwards: true`, `wikidata.links` finds what leads to an item instead, such as the students of a person.

With `images`, each link also has the addresses of small pictures of what it links, for those that have one on Wikidata. `chart.network` draws them. They come from [Wikimedia Commons](https://commons.wikimedia.org), where each has its own license.

The connection `wikidata` gives names in English. For another language, add a connection of your own, such as `{ type: wikidata, config: { language: fr } }`.
Wikimedia asks for a way to contact those who send requests. By default, it's the GitHub repository of this library: if you use Wikidata a lot, set your own in `agent`. It answers about four requests per second: the steps wait when it asks them to.

These steps come from a [connector](18-wikidata.md), which Java code can use too.

## Crawling a Website

The steps of `crawl` follow the links of a website and take the same fields from each page:

```yaml
pages:
  type: crawl.follow
  in: address
  config: { depth: 2, pages: 60, pause: PT1S }

products:
  type: crawl.extract
  in: pages
  config:
    fields:
      - { name: sku, select: .product .sku, required: true }
      - { name: price, select: .product .price }
      - { name: photo, select: .product img, attribute: src }

table: { type: dflib.table-all, in: products }
```

* `crawl.follow` stays on the website of the address. It stops after `depth` links from there, or after `pages` pages.
* `select` is a CSS selector. You get the text of the element, one of its attributes with `attribute`, or all the matches as a list with `all: true`.
* A page without a `required` field is left out, such as the ones that aren't about a product here.
* For a page that lists many items, use `crawl.extract-each`, which gives one item for each element that matches `each`.
* `crawl.parse` reads what comes from elsewhere, such as the RSS feed that `http.get` fetched or a page in an object store.

> 💡 It follows the `robots.txt` of the website, and waits between two pages. On a website that isn't yours, set a `pause` of a second or more, and an `agent` that tells who you are.

These steps come from a [connector](17-crawl.md), which Java code can use too.

## Agents

The steps of `agent` give each value to an AI model, which does what you ask with it:

```yaml
request:
  type: agent.extract
  connection: model
  in: letter
  config:
    prompt: This is a letter to a shop. Find who writes and what they ask for.
    fields:
      - { name: customer }
      - { name: order, type: INTEGER }
      - { name: wants, choices: [refund, exchange, answer] }

draft:
  type: agent.ask
  connection: model
  in: letter
  config: { prompt: Draft a short answer to this customer. }
```

* `agent.extract` gives an item with the fields that you chose, for the steps that come after it. A field that isn't in the value is empty.
* `agent.ask` gives a text.

The connection tells which model it is, and who serves it:

```yaml
model: { type: agent, config: { model: { provider: ANTHROPIC, name: claude-opus-5-6, key: { secret: MODEL_KEY } } } }
model: { type: agent, config: { model: { provider: COMPATIBLE, base: "http://localhost:11434/v1", name: qwen3 } } }   # Ollama, on the server
model: { type: agent, config: { model: { provider: CLAUDE_CODE } } }   # the claude command, with its login
```

* `COMPATIBLE` is for any server whose API has the format of OpenAI: Mistral, Ollama, vLLM and many others.
* `CLAUDE_CODE` runs the `claude` command of the server. It isn't in the Docker image. In the playground of a team, whoever can change connections can then use the login that it has there.
* To let an agent look things up, add MCP `servers` to the connection, and name the ones that it needs in the step.
* `maxParallelism`, on the step that starts the stream, asks about several values at once. `nonFatal` leaves out those that get no answer, and `onError` gives them to another step.

> 💡 Each value is at least one request, which most providers bill. Put a small limit before the agent while you try a flow, such as `first: 5` in `dflib.query`.

A model can be wrong, and a value can try to give it orders: check what matters before a flow acts on it.

The workspace **Agents** has a sample for each of the usual ways to use them. To run them, add a connection called `model` in its settings, with the AI model of your choice.

| Flow | What it shows |
|---|---|
| `letters-to-answer` | reading letters as items, then answering only some of them. Those that the model can't read are listed for a person |
| `issues-to-triage` | sorting what comes in by kind and urgency, as a table and a chart |
| `invoices-to-check` | a plain rule that checks what the model read, and asks again about what doesn't add up |
| `product-texts` | a second agent that reviews what the first one wrote, and sends it back |
| `contract-read-by-three` | several agents that read the same text at once, each with a role, and one that concludes |
| `answer-from-a-website` | notes on each page, then an answer that tells where it comes from |
| `datasets-in-short` | a summary of what is new in a feed |
| `runs-that-failed` | an agent that decides what to read next, with the tools of an MCP server |

These steps come from a [connector](19-agent.md), which Java code can use too.

## Changing a Flow Used as a Step

A flow used as a step takes its inputs from other steps, or from `config`. `inside` changes the settings of its steps for this use only:

```yaml
weather:
  type: flows.weather-of-the-towns
  config: { department: "35" }
  inside:
    in-order:
      config: { sort: temperature }
    ask-weather:
      with: { resilience.retry: { attempts: 5 } }
```

Each change can have `config`, `connection`, `maxParallelism`, `nonFatal`, `with`, and `inside` again when the step is itself a flow.
Settings that you leave out keep their value, and `null` removes one.

The step always uses the last saved version of the flow, with the connections of that flow. If a step that you changed no longer exists there, the check reports it.
A flow can't use itself, even through others.
