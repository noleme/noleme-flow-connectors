# All the Steps

These are the steps that a [flow file](13-flow-files.md) can have, by module, with their settings. Those in **bold** are required.

* A duration is written as `PT30S`, `PT5M`, `PT1H` or `P1D`, for 30 seconds, 5 minutes, an hour or a day.
* A password or a key is never in the file, only the name of a [secret](13-flow-files.md#secrets): `password: { secret: SHOP_PASSWORD }`.
* `fields[].name` is the `name` of each of the `fields`, and `login.user` is the `user` of the `login`.

*In Java* is the class of the step, for [flows written in Java](01-principles.md#steps-by-name). Those without one are methods of `noleme-flow` itself, such as `collect()`: to see them, [write the flow in Java](13-flow-files.md#a-flow-in-java).

In [the playground](playground/modules.md), the same descriptions are in the page *Modules*, and next to each setting when you edit a step.

## flow

The core steps: inputs and results of a run, and ways to stream, join, group and stop values.

| Step | What it does | In Java |
|---|---|---|
| `flow.input-string` | A single-line text, asked for at each run |  |
| `flow.input-text` | A multi-line text, asked for at each run |  |
| `flow.input-number` | A number, asked for at each run |  |
| `flow.input-date` | A date, asked for at each run |  |
| `flow.input-boolean` | True or false, asked for at each run |  |
| `flow.input-choice` | One of several options, asked for at each run |  |
| `flow.input-list` | A list of texts or JSON values, asked for at each run. Use `flow.each` to stream its items |  |
| `flow.input-json` | Any value in JSON, such as an object, asked for at each run |  |
| `flow.collect` | Keeps a value as a result of the run. For the items of a stream, use `flow.collect-all` |  |
| `flow.collect-all` | Keeps all the items of a stream as one result: a list |  |
| `flow.wait-for` | Passes a value on once another step has finished |  |
| `flow.interrupt-if` | Stops a value when a condition is true: the steps after it don't run for that value |  |
| `flow.or` | Takes the first value, or the second one if the first was stopped |  |
| `flow.or-else` | Replaces a stopped value with a default, written in the flow |  |
| `flow.all` | Gathers the items of a stream into a list |  |
| `flow.count` | Counts the items of a stream |  |
| `flow.text` | A fixed text, written in the flow |  |
| `flow.number` | A fixed number, written in the flow |  |
| `flow.date` | A fixed date, written in the flow |  |
| `flow.list` | A fixed list, written in the flow. Use `flow.each` to stream its items |  |
| `flow.sample` | Shows the latest values that go through an output, while the flow runs too. Unlike `flow.collect`, it works inside a stream |  |
| `flow.slow-down` | Waits before passing each value on, to watch a run step by step | `FlowSlowDown` |
| `flow.join` | Joins two lists: by key, end to end, and in other ways | `FlowJoinLists` |
| `flow.enrich` | Adds fields to an item from the list entry that has the same key, such as a customer to each order | `FlowEnrichItem` |
| `flow.pair` | Groups two values into one, each under a name | `FlowPairValues` |
| `flow.merge` | Merges the fields of two items into one | `FlowMergeItems` |
| `flow.join-streams` | Joins the items of two streams that share a key and are close in time. Items need a time: Kafka records have one, and `flow.timed` adds one |  |
| `flow.timed` | Gives each item of a stream a time, for the steps that group or join by time |  |
| `flow.per-period` | Groups the items of a stream by period. A period that isn't over is left for the next run | `FlowGroupByPeriod` |
| `flow.each` | Streams the items of a list | `FlowStreamItems` |
| `flow.split` | Splits a text into a list, at a separator and at line ends. Empty parts are dropped | `FlowSplitText` |
| `flow.field` | Takes one field of an item. Fails if the item doesn't have it | `FlowReadField` |

### Settings of `flow`

| Step | Setting | What it is | Default |
|---|---|---|---|
| `flow.input-string`, `flow.input-text`, `flow.input-date`, `flow.input-json` | **`key`** | The name of the input |  |
|  | `default` | The value used when a run doesn't provide one |  |
|  | `example` | An example shown in the empty field |  |
|  | `description` | Help text shown when starting a run |  |
| `flow.input-number` | **`key`** | The name of the input |  |
|  | `default` | The value used when a run doesn't provide one |  |
|  | `example` | An example shown in the empty field |  |
|  | `min` | The minimum value |  |
|  | `max` | The maximum value |  |
|  | `description` | Help text shown when starting a run |  |
| `flow.input-boolean` | **`key`** | The name of the input |  |
|  | `default` | The value used when a run doesn't provide one | `false` |
|  | `description` | Help text shown when starting a run |  |
| `flow.input-choice` | **`key`** | The name of the input |  |
|  | **`choices`** | The values to choose from |  |
|  | `default` | The value used when a run doesn't provide one |  |
|  | `description` | Help text shown when starting a run |  |
| `flow.input-list` | **`key`** | The name of the input |  |
|  | `of` | How items are read. `TEXT` keeps each one as written. `JSON` accepts numbers, quoted text, objects or any other JSON value | `TEXT` |
|  | `default` | The value used when a run doesn't provide one |  |
|  | `example` | An example shown in the empty field |  |
|  | `description` | Help text shown when starting a run |  |
| `flow.collect`, `flow.collect-all` | **`name`** | The name of the result |  |
| `flow.interrupt-if` | `when` | Whether to stop values when the condition is true or false | `true` |
| `flow.or-else` | **`value`** | The value to continue with: text, a number or any other YAML value |  |
| `flow.text` | **`text`** |  |  |
| `flow.number` | **`number`** |  |  |
| `flow.date` | **`date`** |  |  |
| `flow.list` | **`items`** | The items: text, numbers or any other YAML value |  |
| `flow.sample` | **`name`** |  |  |
|  | `last` | How many of the latest values to keep. The others are only counted | `5` |
| `flow.slow-down` | **`each`** | The pause after each value, such as `PT0.2S` |  |
| `flow.join` | **`how`** | `KEYED` merges items with the same key. `KEYED_LEFT` also keeps unmatched items of the first list. `EXCEPT` keeps only the unmatched ones. `CONCATENATE` puts one list after the other. `ZIP` pairs items by position. `CROSS` pairs every item with every other |  |
|  | `on` | The field to match on, for `KEYED`, `KEYED_LEFT` and `EXCEPT` |  |
|  | `otherOn` | The name of this field in the other list, if it differs |  |
|  | `most` | The maximum number of pairs, for `CROSS`: they are all in memory | `1000000` |
| `flow.enrich` | **`on`** | The field to match on |  |
|  | `otherOn` | The name of this field in the list, if it differs |  |
|  | `unmatched` | What to do with items that have no match. One of `KEEP`, `LEAVE_OUT` | `KEEP` |
| `flow.pair` | `value` | The name of the first value, such as `order` | `value` |
|  | `other` | The name of the second value | `other` |
| `flow.join-streams` | **`on`** | The field to match on |  |
|  | `otherOn` | The name of this field in the other stream, if it differs |  |
|  | **`within`** | The maximum time between two matching items, whichever comes first. `LATEST` and `ALL` wait that long after an item before giving it, as a match can still come |  |
|  | `which` | `EACH` gives one item per match, and nothing without a match. `LATEST` gives each item of the first stream with its last match. `ALL` gives each item with every match, in the field `matches` | `EACH` |
| `flow.timed` | **`field`** | The field with the time of each item, such as `2026-12-26T08:00:00Z` or `2026-12-26` |  |
|  | `late` | How late an item can arrive and still be counted | `PT1M` |
| `flow.per-period` | **`every`** | The length of a period: `PT1H` for an hour, or `P1D` for a day |  |
| `flow.split` | `separator` | The text between two items | `,` |
| `flow.field` | **`field`** | The field to read, such as `customer`. Use `customer.name` for a nested field, or `tags.0` for the first item of a list |  |

## agent

Gives values to an AI agent, with the model of your choice: from Anthropic, from OpenAI, from any server with the same API as OpenAI, such as Mistral or Ollama, or from the `claude` command of the server that runs the flows.

| Step | What it does | In Java |
|---|---|---|
| `agent.ask` | Gives a value to an agent, and returns what it answers as a text | `AgentAsk` |
| `agent.extract` | Has an agent find the fields that you choose in a value, such as a letter or a page, and returns them as an item | `AgentExtractItem` |

### Settings of `agent`

| Step | Setting | What it is | Default |
|---|---|---|---|
| `agent.ask` | **`prompt`** | What to do with the value, such as `Sum up this article in two sentences`. The agent gets the value after it |  |
|  | `instructions` | Who the agent is and the rules that it follows, such as `You write for doctors. Always answer in French` |  |
|  | `servers` | The MCP servers that the agent can use, by their names in the connection |  |
|  | `effort` | How much the model thinks. More is better for hard tasks, but it's slower and it costs more. If empty, the model has its own default. Some models don't take it. One of `LOW`, `MEDIUM`, `HIGH`, `XHIGH`, `MAX` |  |
|  | `longestAnswer` | The longest answer to accept, in tokens, with what the model thinks before it answers. A token is about 4 characters | `16000` |
|  | `turns` | How many times the model can call its tools and read what they return, for one value | `10` |
| `agent.extract` | **`prompt`** | What the value is and what to look for, such as `This is an email from a customer. Find what it asks for` |  |
|  | **`fields`** | The fields to return. A field that isn't in the value is empty |  |
|  | **`fields[].name`** |  |  |
|  | `fields[].type` | The type of the field. A date is a day, without a time. One of `TEXT`, `INTEGER`, `NUMBER`, `BOOLEAN`, `DATE` | `TEXT` |
|  | `fields[].description` | What the field is, for the agent to find it, such as `The total with taxes, in euros` |  |
|  | `fields[].choices` | The only values that a text can have, such as `positive` and `negative` |  |
|  | `fields[].all` | Returns every value as a list, instead of a single one | `false` |
|  | `instructions` | Who the agent is and the rules that it follows, such as `When an amount has no currency, assume euros` |  |
|  | `servers` | The MCP servers that the agent can use, by their names in the connection |  |
|  | `effort` | How much the model thinks. More is better for hard tasks, but it's slower and it costs more. If empty, the model has its own default. Some models don't take it. One of `LOW`, `MEDIUM`, `HIGH`, `XHIGH`, `MAX` |  |
|  | `longestAnswer` | The longest answer to accept, in tokens, with what the model thinks before it answers. A token is about 4 characters | `16000` |
|  | `turns` | How many times the model can call its tools and read what they return, for one value | `10` |

### Connections of `agent`

| Setting | What it is | Default |
|---|---|---|
| **`model`** | The model that answers, and who serves it. `provider: ANTHROPIC` takes **`name`**, **`key`**, `web`, `sites`, `base`, `timeout`, `attempts`. `provider: OPENAI` takes **`name`**, **`key`**, `base`, `timeout`, `attempts`. `provider: COMPATIBLE` takes **`name`**, **`base`**, `key`, `timeout`, `attempts`. `provider: CLAUDE_CODE` takes `name`, `web`, `timeout` |  |
| `servers` | MCP servers that agents can use. Each step names the ones that it needs |  |
| **`servers[].name`** | The name that steps use, in letters, digits, `-` and `_` |  |
| **`servers[].address`** | The address of the server, for the *Streamable HTTP* transport of MCP |  |
| `servers[].token` | Sent to the server as a bearer token. A secret: `{ secret: NAME }` |  |
| `servers[].tools` | The only tools of the server that agents can use. By default, all of them |  |
| `servers[].timeout` | The time limit for each call to the server | `PT10M` |

## archive

Reads the files inside zip and tar archives, one after the other.

| Step | What it does | In Java |
|---|---|---|
| `archive.unzip` | Streams the files of a zip, each with its name and content | `ArchiveUnzip` |
| `archive.untar` | Streams the files of a tar, each with its name and content. Use `commons.gunzip` first if it is compressed | `ArchiveUntar` |

### Settings of `archive`

| Step | Setting | What it is | Default |
|---|---|---|---|
| `archive.unzip`, `archive.untar` | `maxSize` | Maximum size of a file, in bytes. Larger files fail, because each file is held in memory | `50000000` |
|  | `atOnce` | Maximum number of files held in memory at the same time | `1` |

## commons

Converts between formats: JSON, lines of text, and gzip.

| Step | What it does | In Java |
|---|---|---|
| `commons.open-text` | Turns a text into an open file, for the steps that read one, such as a CSV | `CommonsOpenText` |
| `commons.gunzip` | Decompresses gzip | `CommonsGunzip` |
| `commons.gzip` | Compresses with gzip | `CommonsGzip` |
| `commons.parse-json` | Reads a whole content as one JSON value | `CommonsParseJson` |
| `commons.json-values` | Streams the values of a JSON array, or of a text with one value per line, without loading it whole | `CommonsJsonValues` |
| `commons.lines` | Streams the lines of a UTF-8 text | `CommonsSplitLines` |
| `commons.from-json` | Reads a value from its JSON, such as a Kafka record | `CommonsFromJson` |
| `commons.to-json` | Writes a value as JSON | `CommonsToJson` |
| `commons.json-lines` | Writes the items of a list as JSON, one per line. Gives nothing if the list is empty | `CommonsJsonLines` |

## crawl

Follows the links of a website, and extracts data from its pages.

| Step | What it does | In Java |
|---|---|---|
| `crawl.follow` | Streams the pages of a site by following links, from an address or a page. The nearest pages come first, and each comes once. Pages that are too slow are skipped | `CrawlFollowLinks` |
| `crawl.page` | Reads the page at an address. Fails if it is too slow | `CrawlReadPage` |
| `crawl.parse` | Reads content as an HTML page or an XML document | `CrawlParsePage` |
| `crawl.links` | Streams the addresses that a page links to, each once | `CrawlStreamLinks` |
| `crawl.extract` | Extracts fields from a page or an XML document, along with its address | `CrawlExtractItem` |
| `crawl.extract-each` | Streams the items of a page or an XML document, such as the products of a list, each with its fields | `CrawlStreamItems` |

### Settings of `crawl`

| Step | Setting | What it is | Default |
|---|---|---|---|
| `crawl.follow` | `depth` | How many links to follow from the start page. `0` reads only that page | `2` |
|  | `pages` | The maximum number of pages to read | `50` |
|  | `failures` | How many pages in a row can be too slow or fail before the crawl stops, as the site may be down | `5` |
|  | `matching` | Follows only the links whose address matches this regular expression, such as `/products/` |  |
|  | `pause` | The pause between two pages. The site can ask for a longer one | `PT0.2S` |
|  | `agent` | The user agent sent to the site | `noleme-flow` |
|  | `robots` | Respects the site's `robots.txt` | `true` |
|  | `timeout` | The time limit for a page, from the connection to its last byte | `PT30S` |
|  | `redirections` | How many redirections to follow before giving up on a page | `5` |
|  | `largestPage` | The largest page to read, in bytes. Larger ones are left out | `10000000` |
| `crawl.page` | `pause` | The pause between two pages. The site can ask for a longer one | `PT0.2S` |
|  | `agent` | The user agent sent to the site | `noleme-flow` |
|  | `robots` | Respects the site's `robots.txt` | `true` |
|  | `timeout` | The time limit for a page, from the connection to its last byte | `PT30S` |
|  | `redirections` | How many redirections to follow before giving up on a page | `5` |
|  | `largestPage` | The largest page to read, in bytes. Larger ones are left out | `10000000` |
| `crawl.parse` | `as` | One of `HTML`, `XML` | `HTML` |
|  | `address` | The address of the page, used to complete relative links |  |
| `crawl.links` | `select` | A CSS selector for the elements with links, such as `nav a[href]` or `img[src]` | `a[href]` |
|  | `links` | Which links to keep, by where they lead. One of `ALL`, `SAME_SITE`, `OTHER_SITES` | `ALL` |
| `crawl.extract` | **`fields`** |  |  |
|  | **`fields[].name`** |  |  |
|  | `fields[].select` | A CSS selector for the field, such as `.price`. In XML, use a tag name such as `price`, or `dc\|title` with a namespace. By default, the element itself |  |
|  | `fields[].attribute` | Reads this attribute, such as `href`, instead of the text. Relative links become full addresses |  |
|  | `fields[].all` | Returns every match as a list, instead of the first one only | `false` |
|  | `fields[].required` | Skips items without this field, such as pages that aren't about a product | `false` |
| `crawl.extract-each` | **`each`** | A CSS selector for the elements to extract, such as `li.product`. Each one becomes an item |  |
|  | **`fields`** | The fields to extract from each element |  |
|  | **`fields[].name`** |  |  |
|  | `fields[].select` | A CSS selector for the field, such as `.price`. In XML, use a tag name such as `price`, or `dc\|title` with a namespace. By default, the element itself |  |
|  | `fields[].attribute` | Reads this attribute, such as `href`, instead of the text. Relative links become full addresses |  |
|  | `fields[].all` | Returns every match as a list, instead of the first one only | `false` |
|  | `fields[].required` | Skips items without this field, such as pages that aren't about a product | `false` |

## dflib

Works on tables in memory with DFLib: filter, compute, group, join and sort, with expressions written in the flow.

| Step | What it does | In Java |
|---|---|---|
| `dflib.read-csv` | Reads a CSV as a table | `DflibReadCsv` |
| `dflib.one-table` | Reads several CSV files into one table | `DflibOneDataFrame` |
| `dflib.read-json` | Reads a JSON list as a table, with a column for each field | `DflibReadJson` |
| `dflib.table` | Turns a list into a table, with a column for each field | `DflibToTable` |
| `dflib.table-all` | Turns the items of a stream into a table, with a column for each field. Gives nothing if the stream is empty | `DflibGatherTable` |
| `dflib.require-columns` | Fails if a table is missing one of these columns | `DflibRequireColumns` |
| `dflib.query` | Filters, computes, groups, sorts and limits a table, in that order. Each part is optional | `DflibQueryTable` |
| `dflib.where` | Keeps the rows that match a condition | `DflibFilterRows` |
| `dflib.select` | Keeps some columns, or computes new ones | `DflibSelectColumns` |
| `dflib.aggregate` | Groups rows and computes values for each group, such as a total by customer | `DflibGroupRows` |
| `dflib.sort` | Sorts the rows of a table | `DflibSortRows` |
| `dflib.join` | Joins two tables on the columns that have the same values, or side by side, row by row | `DflibJoinTables` |
| `dflib.concat` | Stacks the tables of a stream into one. Columns that some tables lack are left empty for them. Gives nothing if the stream is empty | `DflibStackTables` |
| `dflib.rows` | Streams the rows of a table | `DflibStreamRows` |
| `dflib.list` | Turns a table into a list of items | `DflibListRows` |
| `dflib.write-csv` | Writes a table as a CSV | `DflibWriteCsv` |

### Settings of `dflib`

| Step | Setting | What it is | Default |
|---|---|---|---|
| `dflib.read-csv` | `columns` | The type of each column that isn't text |  |
|  | **`columns[].name`** |  |  |
|  | **`columns[].type`** | One of `INTEGER`, `NUMBER`, `DECIMAL`, `BOOLEAN`, `DATE`, `DATE_TIME` |  |
|  | `separator` | The character between two values | `,` |
| `dflib.one-table` | `nameColumn` | Adds a column with this name, which tells where each row comes from | `file` |
|  | `csv` |  |  |
|  | `csv.columns` | The type of each column that isn't text |  |
|  | **`csv.columns[].name`** |  |  |
|  | **`csv.columns[].type`** | One of `INTEGER`, `NUMBER`, `DECIMAL`, `BOOLEAN`, `DATE`, `DATE_TIME` |  |
|  | `csv.separator` | The character between two values | `,` |
| `dflib.read-json` | `at` | The path to the rows, as in `data.stations`. It can lead to a list, or to an object that becomes one row. If the JSON is itself a list, the path applies to each item. By default, the whole JSON is used |  |
| `dflib.require-columns` | **`columns`** |  |  |
| `dflib.query` | `where` | 1. Filter: the rows to keep, as in `long(amount) > 1000`. Give the type of columns that aren't text, as in `long(amount)`, `decimal(price)` or `date(day)`, except to test for null, as in `amount = null`. To look for a number in a list, write `castAsInt(code) in (1, 2)` |  |
|  | `columns` | 2. Compute: the columns to keep or create, as in `customer, long(amount) / 100 as euros` |  |
|  | `by` | 3. Group: the columns to group by. Each group becomes one row, with the columns set in `values` |  |
|  | `values` | The columns of each group, as in `customer, count() as orders`. If `by` is empty, the result is a single row. Without any value, the minimum, maximum and median are 0 for `long(x)` and `double(x)`, and empty for `decimal(x)` |  |
|  | `sort` | 4. Sort: the sort order, as in `long(orders) desc, customer` |  |
|  | `first` | 5. Limit: how many rows to keep from the top |  |
| `dflib.where` | **`condition`** | The rows to keep, as in `long(amount) > 1000 and customer = 'ada'`. Give the type of columns that aren't text, as in `long(amount)`, `decimal(price)` or `date(day)`, except to test for null, as in `amount = null`. To look for a number in a list, write `castAsInt(code) in (1, 2)` |  |
| `dflib.select` | **`columns`** | The columns to keep or create, as in `customer, long(amount) / 100 as euros`. Give the type of columns that aren't text, as in `long(amount)`, `decimal(price)` or `date(day)`, except to test for null, as in `amount = null`. To look for a number in a list, write `castAsInt(code) in (1, 2)` |  |
| `dflib.aggregate` | **`by`** | The columns to group by. If empty, the result is a single row |  |
|  | **`values`** | The columns of the result, as in `customer, count() as orders, sum(long(amount)) as total`. Give the type of columns that aren't text, as in `long(amount)`, `decimal(price)` or `date(day)`, except to test for null, as in `amount = null`. To look for a number in a list, write `castAsInt(code) in (1, 2)`. Without any value, the minimum, maximum and median are 0 for `long(x)` and `double(x)`, and empty for `decimal(x)` |  |
| `dflib.sort` | **`by`** | The sort order, as in `long(total) desc, customer` |  |
| `dflib.join` | `on` | The columns to match, present in both tables. Not used by `ZIP` |  |
|  | `how` | How rows are matched. `LEFT` also keeps unmatched rows of the first table, `RIGHT` those of the other one, and `FULL` both. `ZIP` pairs rows by position, for example with an API's answer to a list. One of `INNER`, `LEFT`, `RIGHT`, `FULL`, `ZIP` | `INNER` |

## files

Reads and writes files in a folder of the server that runs the flows.

| Step | What it does | In Java |
|---|---|---|
| `files.open` | Streams the files of the folder, each with its name and content | `FilesOpenFolder` |
| `files.read` | Opens the file that has the given name | `FilesReadFile` |
| `files.write` | Writes bytes to a file. The file only appears once it is complete | `FilesWriteFile` |
| `files.save` | Saves each content as a file, under its name | `FilesSaveAll` |
| `files.write-lines` | Writes the items of a stream to one file, one per line. Texts and bytes are written as they are, anything else as JSON | `FilesWriteItems` |

### Settings of `files`

| Step | Setting | What it is | Default |
|---|---|---|---|
| `files.open` | `glob` | Which files to read: `*.csv` in the folder itself, or `**.csv` in subfolders too | `**` |
|  | `atOnce` | Maximum number of files open at the same time | `1` |
| `files.save` | `into` | The subfolder to write to |  |
| `files.write-lines` | `gzip` | Compresses the file with gzip | `false` |

### Connections of `files`

| Setting | What it is | Default |
|---|---|---|
| **`path`** | The path of the folder on the server that runs the flows. Steps can't reach files outside it |  |

## http

Reads from web servers and APIs, page after page when an API has several, and sends to them.

| Step | What it does | In Java |
|---|---|---|
| `http.get` | Fetches an address, and opens the answer | `HttpGet` |
| `http.get-each` | Fetches an address for each value, and opens the answer | `HttpGetEach` |
| `http.send` | Sends a value to an address, to create, change or remove something, and opens the answer | `HttpSend` |
| `http.pages` | Follows the pages of an API that tells where the next one is, and streams them. Each page is a list: use `flow.each` for its items | `HttpFollowPages` |
| `http.numbered-pages` | Asks an API for its pages by their number, until one is empty, and streams them. Each page is a list: use `flow.each` for its items | `HttpCountPages` |

### Settings of `http`

| Step | Setting | What it is | Default |
|---|---|---|---|
| `http.get` | **`path`** | A path under the connection's base address, such as `rates`, or a full address if it has none |  |
|  | `onTimeout` | What to do if the time limit of the connection comes while the answer is being read. `FAIL` stops the run. `END` takes the answer as over, for one that never ends: the run goes on with what came until then | `FAIL` |
| `http.get-each` | `path` | The path to request. `{}` is replaced with the value, as in `products/{}`, and `{name}` with one of its fields, as in `map?x={place.x}`. For a table or a list, `{name}` becomes all its values, as in `12,15,18`, so watch the length of the address | `{}` |
| `http.send` | `path` | Where to send it, under the address of the connection. By default, that address itself, as for a webhook. `{}` is replaced with the value, and `{name}` with one of its fields, as in `orders/{id}` |  |
|  | `method` | What the server is asked to do. Most APIs create with `POST`, replace with `PUT`, change with `PATCH` and remove with `DELETE` | `POST` |
|  | `body` | What is sent: the value as `JSON`, its fields as those of a `FORM`, or `NOTHING` but the address. Texts and bytes are sent as they are. By default, `JSON`, and `NOTHING` with `DELETE` |  |
|  | `contentType` | The type of what is sent, for a text or bytes that aren't JSON, such as `text/csv`. By default, that of `body` |  |
|  | `headers` | Other headers, such as an `Idempotency-Key` that keeps a second attempt from creating twice. `{name}` in a value is replaced with a field of what is sent. They aren't for passwords, which go in the connection |  |
|  | **`headers[].name`** |  |  |
|  | **`headers[].value`** |  |  |
| `http.pages` | **`path`** | The path of the first page |  |
|  | `items` | The field with the items of a page, as in `results` or `data.orders`. By default, the page is the list itself |  |
|  | `next` | The field that tells the next page, as in `next` or `paging.next`. When it's missing or empty, the page is the last one. By default, the `Link` header tells it, as with GitHub |  |
|  | `nextPath` | The path of the next page, when `next` only has a cursor: `{}` is replaced with it, as in `orders?after={}`. By default, `next` has the path itself |  |
| `http.numbered-pages` | **`path`** | The path of a page. `{}` is replaced with its number, as in `orders?page={}&size=100` |  |
|  | `items` | The field with the items of a page, as in `results` or `data.orders`. By default, the page is the list itself |  |
|  | `first` | The number of the first page. Use `0` for an API that counts items instead of pages, as in `orders?offset={}&limit=100` | `1` |
|  | `step` | For an API that counts items, the size of a page, such as `100`. If the server gives fewer, the next page starts after the ones it gave | `1` |

### Connections of `http`

| Setting | What it is | Default |
|---|---|---|
| `base` | The base address. Steps then use paths under it and can't reach other addresses. If empty, steps use full addresses |  |
| `address` | The base address as a secret, instead of `base`. For a webhook: whoever knows its address can post there. A secret: `{ secret: NAME }` |  |
| `token` | Sent with each request as a bearer token. A secret: `{ secret: NAME }` |  |
| `login` | A user and a password, sent with each request (HTTP Basic) |  |
| **`login.user`** |  |  |
| **`login.password`** | A secret: `{ secret: NAME }` |  |
| `key` | A key, sent with each request in a header of its own |  |
| `key.header` | The name of the header that the server reads | `X-Api-Key` |
| **`key.value`** | A secret: `{ secret: NAME }` |  |
| `accept` | The format to request, such as `application/json` |  |
| `headers` | Other headers, sent with each request, such as the version of the API to use. They aren't for passwords, which are secrets |  |
| **`headers[].name`** |  |  |
| **`headers[].value`** |  |  |
| `agent` | The name sent with each request, to say who is asking. Some APIs ask for the name of your application, and a way to contact you | `noleme-flow` |
| `timeout` | The time limit for a full response. Raise it for large downloads and for responses that never end | `PT2M` |
| `connectTimeout` | How long to wait for the server to accept a connection | `PT30S` |

## jdbc

Queries and updates SQL databases: SQLite and PostgreSQL.

| Step | What it does | In Java |
|---|---|---|
| `jdbc.query` | Streams the rows of a query, without loading them all | `JdbcQueryRows` |
| `jdbc.query-each` | Runs a query for each item, and streams its rows | `JdbcQueryItems` |
| `jdbc.lookup` | Runs a query for an item, and gives its rows as a list | `JdbcLookUpItem` |
| `jdbc.write` | Runs a statement for each item, all in one transaction, and gives the number of items | `JdbcWriteItems` |
| `jdbc.write-each` | Runs a statement for each item, each in its own transaction, and passes the item on | `JdbcWriteItem` |

### Settings of `jdbc`

| Step | Setting | What it is | Default |
|---|---|---|---|
| `jdbc.query` | **`sql`** | The SQL to run, with the rights of the connection's user. An input such as `${day}` is always a value |  |
| `jdbc.query-each`, `jdbc.lookup`, `jdbc.write`, `jdbc.write-each` | **`sql`** | The SQL to run for each item. Use `:name` for one of its fields, or `:value` for an item without fields |  |

### Connections of `jdbc`

| Setting | What it is | Default |
|---|---|---|
| **`url`** | The JDBC address, such as `jdbc:postgresql://localhost:5432/shop`. It can have settings of the driver, such as `?sslmode=require` |  |
| `user` |  |  |
| `password` | A secret: `{ secret: NAME }` |  |
| `maxConnections` | The maximum number of open connections. Steps wait when all are in use | `10` |
| `timeout` | How long to wait for a connection, before the step fails | `PT30S` |
| `initialSql` | SQL to run on each new connection, such as `set search_path to sales` or `set statement_timeout to '5min'` |  |

## kafka

Reads the records of Kafka topics, once each, and sends new ones.

| Step | What it does | In Java |
|---|---|---|
| `kafka.available` | Streams the records that a topic holds when the run starts, in order of time | `KafkaStreamAvailable` |
| `kafka.read` | Streams the records of a topic as they arrive, until the run is stopped | `KafkaStreamTopic` |
| `kafka.send` | Sends an item as a record. Texts and bytes are sent as they are, anything else as JSON | `KafkaSendItem` |
| `kafka.send-all` | Sends all the items of a stream at once, which is much faster, and gives the number of items | `KafkaSendItems` |

### Settings of `kafka`

| Step | Setting | What it is | Default |
|---|---|---|---|
| `kafka.available`, `kafka.read` | **`topic`** |  |  |
|  | **`group`** | The consumer group. Kafka remembers what each group has read, and the next run continues from there. Give each flow its own: flows that share one also share the records, so each only gets some of them |  |
|  | `start` | Where a new group starts: with the oldest records of the topic, or with those sent from now on. One of `EARLIEST`, `LATEST` | `EARLIEST` |
|  | `limit` | Maximum number of records to read in a run. The next run reads the others. If the flow groups them by time, it has to be more than a group holds |  |
|  | `timed` | Whether each record has the time when it was sent, for the steps that group or join by time. Turn it off to use a time that is in the data, with `flow.timed` | `true` |
|  | `late` | How late a record can arrive and still be counted, when it's timed | `PT1M` |
|  | `atOnce` | Maximum number of records processed at the same time. Records with the same key stay in order | `1` |
|  | `batch` | Number of records to fetch at a time. Lower it when records are large: a few times as many are kept in memory, for each partition | `500` |
|  | `idleAfter` | How long to wait for a partition that has nothing new, before reading the others without it. Raise it if the flow joins topics by time | `PT1S` |
| `kafka.send`, `kafka.send-all` | **`topic`** |  |  |
|  | `key` | The field to use as the key. Records with the same key stay in order |  |

### Connections of `kafka`

| Setting | What it is | Default |
|---|---|---|
| **`servers`** | The addresses of some brokers, such as `localhost:9092`. Separate them with commas |  |
| `login` | The user that connects, if the brokers require one |  |
| **`login.user`** |  |  |
| **`login.password`** | A secret: `{ secret: NAME }` |  |
| `login.mechanism` | The mechanism that the brokers require. One of `PLAIN`, `SCRAM_SHA_256`, `SCRAM_SHA_512` | `PLAIN` |
| `tls` | Connects to the brokers over TLS | `false` |
| `certificates` | For TLS with a private authority, or with a certificate for each client |  |
| `certificates.authority` | The certificate of the authority that signed those of the brokers, if it isn't a public one. In PEM format. A secret: `{ secret: NAME }` |  |
| `certificates.client` | The certificate that identifies this client, if the brokers require one. In PEM format. A secret: `{ secret: NAME }` |  |
| `certificates.key` | The private key of the client's certificate. In PEM format, without a password. A secret: `{ secret: NAME }` |  |
| `timeout` | How long to wait for brokers that don't answer, before the step fails | `PT1M` |
| `compression` | How records are compressed when they are sent. One of `NONE`, `GZIP`, `SNAPPY`, `LZ4`, `ZSTD` | `NONE` |
| `clientId` | The name that brokers show in their logs, and use for quotas |  |

## resilience

Wraps a step to handle slow or failing calls: retries, a time limit, and a circuit breaker.

| Step | What it does | In Java |
|---|---|---|
| `resilience.limit` | Fails a step that takes longer than a given time | `ResilienceLimit` |
| `resilience.breaker` | Stops calling a step that keeps failing, for a while | `ResilienceBreaker` |
| `resilience.retry` | Calls a step again after a failure | `ResilienceRetry` |

### Settings of `resilience`

| Step | Setting | What it is | Default |
|---|---|---|---|
| `resilience.limit` | **`after`** | The time limit, such as `PT10S`. If the step is tried again, it applies to each attempt |  |
| `resilience.breaker` | `calls` | How many of the latest calls to look at. The step is always called until there are that many | `20` |
|  | `failures` | The percentage of these calls that have to fail for the breaker to stop calling the step | `50` |
|  | `pause` | How long the step then fails immediately, before it is called again | `PT30S` |
| `resilience.retry` | `attempts` | How many attempts to make, including the first one | `3` |
|  | `pause` | About how long to wait before the second attempt | `PT0.5S` |
|  | `slower` | How much longer each wait is than the previous one: `2` doubles it | `2` |

## s3

Lists, reads and writes objects in Amazon S3, or a compatible store.

| Step | What it does | In Java |
|---|---|---|
| `s3.at` | A fixed location: an object, or a prefix | `S3ObjectAt` |
| `s3.under` | Builds a location from a value, such as a day or a name | `S3ObjectNamed` |
| `s3.list` | Streams the locations of the objects under a prefix | `S3ListObjects` |
| `s3.open` | Streams the objects under a prefix, each with its name and content | `S3OpenObjects` |
| `s3.read` | Opens an object | `S3ReadObject` |
| `s3.write` | Writes bytes as an object | `S3WriteObject` |
| `s3.save` | Saves content as an object, in parts if it is large | `S3SaveObject` |
| `s3.save-all` | Saves each content as an object, under its name | `S3SaveObjects` |
| `s3.write-lines` | Writes the items of a stream to one object, one per line. Texts and bytes are written as they are, anything else as JSON | `S3WriteItemsToObject` |
| `s3.copy` | Copies an object within the store | `S3CopyObject` |
| `s3.move` | Moves objects within the store, and gives their new locations | `S3MoveObjects` |
| `s3.delete` | Deletes an object | `S3DeleteObject` |
| `s3.missing` | Keeps the objects that have no copy yet, and gives the location of each copy | `S3MissingCopies` |

### Settings of `s3`

| Step | Setting | What it is | Default |
|---|---|---|---|
| `s3.at` | **`bucket`** |  |  |
|  | **`key`** | The key of an object, or a prefix that ends with `/` |  |
| `s3.under` | **`bucket`** |  |  |
|  | **`path`** | The path, where `{}` is replaced with the value, as in `orders/{}/` |  |
| `s3.list` | `atOnce` | Maximum number of files processed at the same time | `1` |
| `s3.open` | `atOnce` | Maximum number of files open at the same time | `1` |
| `s3.write` | `ifAbsent` | Keeps an existing object instead of replacing it | `false` |
| `s3.save-all` | **`bucket`** |  |  |
|  | `prefix` | The prefix to save under. It ends with `/` |  |
| `s3.write-lines` | `gzip` | Compresses the file with gzip | `false` |
| `s3.move`, `s3.missing` | **`bucket`** |  |  |
|  | **`prefix`** | Text added before the key of each object |  |

### Connections of `s3`

| Setting | What it is | Default |
|---|---|---|
| `endpoint` | The address of the store, if it isn't Amazon S3 |  |
| `region` |  | `us-east-1` |
| `accessKey` | The access key. If empty, Amazon S3 uses the credentials of the server, and other stores are read anonymously. A secret: `{ secret: NAME }` |  |
| `secretKey` | A secret: `{ secret: NAME }` |  |
| `sessionToken` | The session token that comes with temporary keys. A secret: `{ secret: NAME }` |  |
| `timeout` | The time limit for a request, with its retries. No limit if empty |  |

## tablesaw

Works on tables in memory with Tablesaw: typed CSV reading, totals and sorting.

| Step | What it does | In Java |
|---|---|---|
| `tablesaw.read-csv` | Reads a CSV as a table. Fails if a column is missing | `TablesawReadCsv` |
| `tablesaw.one-table` | Reads several CSV files into one table | `TablesawOneTable` |
| `tablesaw.summarize` | Groups rows and computes totals, such as the amount by customer | `TablesawSummarizeRows` |
| `tablesaw.sort` | Sorts the rows of a table | `TablesawSortRows` |
| `tablesaw.rows` | Streams the rows of a table | `TablesawStreamRows` |
| `tablesaw.write-csv` | Writes a table as a CSV | `TablesawWriteCsv` |

### Settings of `tablesaw`

| Step | Setting | What it is | Default |
|---|---|---|---|
| `tablesaw.read-csv` | `columns` | The columns to read, with their types. If empty, all columns are read as text |  |
|  | **`columns[].name`** |  |  |
|  | `columns[].type` | One of `TEXT`, `INTEGER`, `NUMBER`, `BOOLEAN`, `DATE`, `DATE_TIME` | `TEXT` |
|  | `columns[].header` | The name of the column in the file, if it differs |  |
|  | `columns[].index` | The position of the column in the file, from 0, instead of its name |  |
|  | `separator` | The character between two values | `,` |
|  | `header` | The first line has the column names | `true` |
|  | `charset` |  | `UTF-8` |
| `tablesaw.one-table` | `nameColumn` | Adds a column with this name, which tells where each row comes from | `file` |
|  | `csv` |  |  |
|  | `csv.columns` | The columns to read, with their types. If empty, all columns are read as text |  |
|  | **`csv.columns[].name`** |  |  |
|  | `csv.columns[].type` | One of `TEXT`, `INTEGER`, `NUMBER`, `BOOLEAN`, `DATE`, `DATE_TIME` | `TEXT` |
|  | `csv.columns[].header` | The name of the column in the file, if it differs |  |
|  | `csv.columns[].index` | The position of the column in the file, from 0, instead of its name |  |
|  | `csv.separator` | The character between two values | `,` |
|  | `csv.header` | The first line has the column names | `true` |
|  | `csv.charset` |  | `UTF-8` |
| `tablesaw.summarize` | **`by`** | The columns to group by. If empty, the result is a single row |  |
|  | **`of`** | The columns to add up |  |
|  | **`functions`** | Any of `SUM`, `MEAN`, `MEDIAN`, `MIN`, `MAX`, `COUNT` |  |
| `tablesaw.sort` | **`by`** | The columns to sort by, most important first. Start a name with `-` for descending order |  |

## wikidata

Reads [Wikidata](https://www.wikidata.org), the free knowledge base with over 100 million items.

| Step | What it does | In Java |
|---|---|---|
| `wikidata.search` | Finds items or properties by their name, the best matches first | `WikidataSearch` |
| `wikidata.find` | Finds the items that match, such as the cities of a country, with the properties you choose | `WikidataFindItems` |
| `wikidata.read` | Reads the properties of items, from their ids | `WikidataReadItems` |
| `wikidata.links` | Follows the links of items to others, such as the parents of a person, then theirs | `WikidataFollowLinks` |
| `wikidata.query` | Runs a query in SPARQL, and returns its rows | `WikidataQuery` |

### Settings of `wikidata`

| Step | Setting | What it is | Default |
|---|---|---|---|
| `wikidata.search` | `among` | What to look for: `ITEMS`, such as people and places, or `PROPERTIES`, such as `influenced by` | `ITEMS` |
|  | `first` | How many to return at most. Items with that exact name come first, and the best known before the others | `5` |
| `wikidata.find` | `is` | The kinds of items, such as `Q515` for cities or `Q5` for people. Their subclasses count too |  |
|  | `where` | What the items need. All of these have to match |  |
|  | **`where[].property`** | The property, such as `P30` for the continent. `P131*` follows it any number of times, for what is in a region, or in a part of it |  |
|  | `where[].value` | Its value: the id of an item, such as `Q46` for Europe, or a text, such as `FR` for a country code. By default, any value |  |
|  | `former` | Includes what has ended, such as former countries | `false` |
|  | `properties` | The columns to add to `id`, `name` and `description`. `wikidata.search` finds the id of a property |  |
|  | **`properties[].name`** | The name of the column, such as `population` |  |
|  | **`properties[].property`** | The property, such as `P1082`. Use `/` to go through another item, as in `P19/P625` for the location of the place of birth |  |
|  | `properties[].all` | Returns every value as a list, instead of a single one | `false` |
|  | `sort` | One of the columns, such as `population desc` for the largest first. Items without a value for it are left out. By default, the items come in any order |  |
|  | `first` | How many items to return at most | `100` |
| `wikidata.read` | `field` | The field with the id, when the values are items rather than ids | `id` |
|  | `properties` | The columns to add to `id`, `name` and `description`. `wikidata.search` finds the id of a property |  |
|  | **`properties[].name`** | The name of the column, such as `population` |  |
|  | **`properties[].property`** | The property, such as `P1082`. Use `/` to go through another item, as in `P19/P625` for the location of the place of birth |  |
|  | `properties[].all` | Returns every value as a list, instead of a single one | `false` |
| `wikidata.links` | `field` | The field with the id, when the values are items rather than ids | `id` |
|  | `properties` | The properties to follow, such as `P737` for `influenced by`. By default, all those that lead to an item |  |
|  | `depth` | How many links away from the first items to go | `1` |
|  | `backwards` | Follows the links that lead to an item, instead of those that start from it | `false` |
|  | `most` | How many links to return at most, the nearest first | `200` |
|  | `images` | Adds the address of a picture of each item, if it has one, in `from_image` and `to_image`. `chart.network` draws them | `false` |
| `wikidata.query` | **`sparql`** | The query, in SPARQL. The usual prefixes, such as `wd:` and `wdt:`, are known. Add a `LIMIT` for it to stay small |  |

### Connections of `wikidata`

| Setting | What it is | Default |
|---|---|---|
| `language` | The language of names and descriptions, such as `fr`. Those that don't exist in it are in English | `en` |
| `agent` | The name sent with each request, to say who is asking. By default, it leads to the GitHub repository of this library. If you use Wikidata a lot, set the name of your application and a way to contact you, as in `my-app/1.0 (https://example.org)` | `noleme-flow (https://github.com/noleme/noleme-flow-connectors)` |
| `queries` | The address that answers queries in SPARQL | `https://query-next.wikidata.org/sparql` |
| `search` | The address that finds items by their name | `https://www.wikidata.org/w/api.php` |
| `timeout` | The time limit for an answer. Wikidata itself stops a query after 60 seconds | `PT1M5S` |
| `attempts` | How many times to ask before giving up, when Wikidata is too busy to answer | `4` |
| `pause` | The pause before asking again, when Wikidata doesn't say how long to wait | `PT5S` |
| `longestPause` | The longest pause to accept, when Wikidata says how long to wait | `PT1M` |
| `itemsPerQuery` | How many items to ask about in one query. Lower it if queries take too long | `1000` |
| `matches` | How many matches to compare when searching for an item. Wikidata returns 50 at most | `50` |
| `largestAnswer` | The largest answer to accept, in bytes | `50000000` |
| `imageWidth` | The width of pictures, in pixels | `120` |
| `longestReason` | How much to show of the reason when Wikidata refuses a query, in characters | `300` |

# Only in the Playground

## chart

Draws charts, maps and networks from a table.

| Step | What it does | In Java |
|---|---|---|
| `chart.bar` | Draws a bar for each row, side by side or stacked. Bars are horizontal for names, and vertical for dates and numbers. Shows the first 200 rows | `ChartDrawBars` |
| `chart.line` | Draws a line for each numeric column, or stacked areas, such as a rate day after day. Shows the first 5,000 rows | `ChartDrawLines` |
| `chart.scatter` | Draws a dot for each row, to see how two numbers relate. Shows the first 5,000 rows | `ChartDrawScatter` |
| `chart.distribution` | Shows how the values of a numeric column are spread: a histogram, or a box plot for each group. Uses all the rows | `ChartDrawDistribution` |
| `chart.heatmap` | Shades a cell where two columns meet, such as the orders by day and hour. Shows the first 5,000 rows | `ChartDrawHeatMap` |
| `chart.number` | Shows the numbers of the first row in large type, such as a total | `ChartDrawNumbers` |
| `chart.map` | Puts each row on a map, with a pictogram and a name. Shows the first 5,000 rows that have a location | `ChartDrawMap` |
| `chart.map-bubbles` | Draws a circle for each row on a map, larger for a larger number, such as the population of cities. Shows the first 5,000 rows that have a location | `ChartDrawMapBubbles` |
| `chart.map-density` | Shows where most rows are on a map, with shaded hexagons. For many places, or for the average of a number around each. Uses all the rows | `ChartDrawMapDensity` |
| `chart.map-areas` | Shades countries or French departments by a number, with one row for each. The borders are built in: the table only needs a code or a name | `ChartDrawMapAreas` |
| `chart.map-links` | Draws each row as a line between two places on a map, such as flights. Shows the first 500 rows | `ChartDrawMapLinks` |
| `chart.map-path` | Draws the way that something went on a map, from place to place in the order of the rows. Shows the first 5,000 rows | `ChartDrawMapPath` |
| `chart.network` | Draws each row as a link between two things, such as who influenced whom. Shows the first 500 links | `ChartDrawNetwork` |

### Settings of `chart`

| Step | Setting | What it is | Default |
|---|---|---|---|
| `chart.bar` | `x` | The column for the horizontal axis: ISO dates or months, numbers or names. By default, the first column with dates, or else with text |  |
|  | `y` | The columns with the numbers. They share one scale, so use the same unit. By default, all numeric columns |  |
|  | `color` | The column to color by, such as the shop, when all numbers are in one column. Rows with the same `x` and color are added up. When there are many, the largest ones keep a color and the rest are grouped. If `x` or `y` is also empty, this column is detected when `x` repeats |  |
|  | `title` | The title of the chart |  |
|  | `unit` | The unit shown next to the numbers, such as `€` or `°C` |  |
|  | `stacked` | Stacks the bars instead of placing them side by side | `false` |
|  | `share` | Shows percentages instead of values: the share of each part in its bar, or of each bar in the total | `false` |
|  | `apart` | Draws a small chart for each column or color, side by side. Each column then gets its own scale, which helps when units differ. By default, this happens when `y` and `levels` are empty and one column has much larger numbers than another |  |
|  | `levels` | Reference lines across the chart, such as a target or a limit |  |
|  | **`levels[].at`** | The value to draw the line at |  |
|  | `levels[].name` | The label of the line, such as `target` |  |
|  | `shades` | The color of a single-color chart. One of `BLUE`, `ORANGE`, `GREEN`, `PINK`, `VIOLET`, `RED` | `BLUE` |
|  | `tooltip` | The text shown on hover, in Markdown. Use `{name}` for a column, as in `**{name}**: {bikes} bikes`, or `{place.x}` for a nested field. By default, it lists the columns that are drawn |  |
|  | `tooltipImages` | Shows the images of `tooltip`, as in `![{name}]({photo})`, instead of links to them. `BLOCK` puts each one on a line of its own, and `LEFT` puts it on the left, with the text around it. Their addresses must be in `https`. The browser of whoever points at the chart loads them from there |  |
| `chart.line` | `x` | The column for the horizontal axis: ISO dates or months, numbers or names. By default, the first column with dates, or else with text |  |
|  | `y` | The columns with the numbers. They share one scale, so use the same unit. By default, all numeric columns |  |
|  | `color` | The column to color by, such as the shop, when all numbers are in one column. Rows with the same `x` and color are added up. When there are many, the largest ones keep a color and the rest are grouped. If `x` or `y` is also empty, this column is detected when `x` repeats |  |
|  | `title` | The title of the chart |  |
|  | `unit` | The unit shown next to the numbers, such as `€` or `°C` |  |
|  | `stacked` | Draws stacked areas instead of lines, to show the total | `false` |
|  | `apart` | Draws a small chart for each column or color, side by side. Each column then gets its own scale, which helps when units differ. By default, this happens when `y` and `levels` are empty and one column has much larger numbers than another |  |
|  | `levels` | Reference lines across the chart, such as a target or a limit |  |
|  | **`levels[].at`** | The value to draw the line at |  |
|  | `levels[].name` | The label of the line, such as `target` |  |
|  | `shades` | The color of a single-color chart. One of `BLUE`, `ORANGE`, `GREEN`, `PINK`, `VIOLET`, `RED` | `BLUE` |
|  | `tooltip` | The text shown on hover, in Markdown. Use `{name}` for a column, as in `**{name}**: {bikes} bikes`, or `{place.x}` for a nested field. By default, it lists the columns that are drawn |  |
|  | `tooltipImages` | Shows the images of `tooltip`, as in `![{name}]({photo})`, instead of links to them. `BLOCK` puts each one on a line of its own, and `LEFT` puts it on the left, with the text around it. Their addresses must be in `https`. The browser of whoever points at the chart loads them from there |  |
| `chart.scatter` | `x` | The numeric column for the horizontal axis. By default, the first one |  |
|  | `y` | The numeric column for the vertical axis. By default, the next one |  |
|  | `color` | The column to color by. Numbers are shown as shades. For other values, the three most frequent ones get a color and the rest are grouped |  |
|  | `shades` | The base color for numeric shades, or for everything when no color column is set. One of `BLUE`, `ORANGE`, `GREEN`, `PINK`, `VIOLET`, `RED` | `BLUE` |
|  | `size` | The numeric column that sets the size of each dot |  |
|  | `title` | The title of the chart |  |
|  | `tooltip` | The text shown on hover, in Markdown. Use `{name}` for a column, as in `**{name}**: {bikes} bikes`, or `{place.x}` for a nested field. By default, it lists the columns that are drawn |  |
|  | `tooltipImages` | Shows the images of `tooltip`, as in `![{name}]({photo})`, instead of links to them. `BLOCK` puts each one on a line of its own, and `LEFT` puts it on the left, with the text around it. Their addresses must be in `https`. The browser of whoever points at the chart loads them from there |  |
| `chart.distribution` | `x` | The column with the numbers. By default, the first numeric column |  |
|  | `by` | Draws one box plot for each value of this column, instead of a single histogram |  |
|  | `step` | The width of each histogram bar, such as `0.5`. By default, a round number that fits the data |  |
|  | `title` | The title of the chart |  |
|  | `unit` | The unit shown next to the numbers, such as `€` or `°C` |  |
|  | `shades` | The color of a single-color chart. One of `BLUE`, `ORANGE`, `GREEN`, `PINK`, `VIOLET`, `RED` | `BLUE` |
| `chart.heatmap` | `x` | The column for the horizontal axis, such as the hour. By default, the first column with dates, or else with text |  |
|  | `y` | The column for the vertical axis, such as the day of the week. By default, the next column |  |
|  | `color` | The column with the numbers to shade by. By default, the last numeric column |  |
|  | `shades` | The base color of the shades. One of `BLUE`, `ORANGE`, `GREEN`, `PINK`, `VIOLET`, `RED` | `BLUE` |
|  | `title` | The title of the chart |  |
|  | `unit` | The unit shown next to the numbers, such as `€` or `°C` |  |
|  | `tooltip` | The text shown on hover, in Markdown. Use `{name}` for a column, as in `**{name}**: {bikes} bikes`, or `{place.x}` for a nested field. By default, it lists the columns that are drawn |  |
|  | `tooltipImages` | Shows the images of `tooltip`, as in `![{name}]({photo})`, instead of links to them. `BLOCK` puts each one on a line of its own, and `LEFT` puts it on the left, with the text around it. Their addresses must be in `https`. The browser of whoever points at the chart loads them from there |  |
| `chart.number` | `y` | The columns with the numbers. By default, all numeric columns |  |
|  | `title` | The title of the chart |  |
|  | `unit` | The unit shown next to the numbers, such as `€` or `°C` |  |
| `chart.map` | `latitude` | The column with the latitude, in degrees. By default, the one named `lat` or `latitude` |  |
|  | `longitude` | The column with the longitude, in degrees. By default, the one named `lon`, `lng`, `long` or `longitude` |  |
|  | `name` | The label next to each place, with columns in braces, as in `{town} {temperature} °C`. Overlapping labels appear when you zoom in, and the first rows have priority |  |
|  | `pictogram` | A pictogram such as `pin`, `home` or `bolt`, or an emoji. You can also take it from a column, as in `{kind}` | `pin` |
|  | `color` | The column to color by. Numbers are shown as shades. For other values, the three most frequent ones get a color and the rest are grouped |  |
|  | `shades` | The base color for numeric shades, or for everything when no color column is set. One of `BLUE`, `ORANGE`, `GREEN`, `PINK`, `VIOLET`, `RED` | `BLUE` |
|  | `title` | The title of the chart |  |
|  | `tooltip` | The text shown on hover, in Markdown. Use `{name}` for a column, as in `**{name}**: {bikes} bikes`, or `{place.x}` for a nested field. By default, it lists the columns that are drawn |  |
|  | `tooltipImages` | Shows the images of `tooltip`, as in `![{name}]({photo})`, instead of links to them. `BLOCK` puts each one on a line of its own, and `LEFT` puts it on the left, with the text around it. Their addresses must be in `https`. The browser of whoever points at the chart loads them from there |  |
| `chart.map-bubbles` | `size` | The column with the number that the circles stand for. Rows without a number above 0 are left out. By default, the first numeric column that isn't a location |  |
|  | `latitude` | The column with the latitude, in degrees. By default, the one named `lat` or `latitude` |  |
|  | `longitude` | The column with the longitude, in degrees. By default, the one named `lon`, `lng`, `long` or `longitude` |  |
|  | `name` | The label next to each circle, with columns in braces, as in `{town}`. The largest circles have priority, and the others appear when you zoom in |  |
|  | `color` | The column to color by. Numbers are shown as shades. For other values, the three most frequent ones get a color and the rest are grouped |  |
|  | `shades` | The base color for numeric shades, or for everything when no color column is set. One of `BLUE`, `ORANGE`, `GREEN`, `PINK`, `VIOLET`, `RED` | `BLUE` |
|  | `title` | The title of the chart |  |
|  | `tooltip` | The text shown on hover, in Markdown. Use `{name}` for a column, as in `**{name}**: {bikes} bikes`, or `{place.x}` for a nested field. By default, it lists the columns that are drawn |  |
|  | `tooltipImages` | Shows the images of `tooltip`, as in `![{name}]({photo})`, instead of links to them. `BLOCK` puts each one on a line of its own, and `LEFT` puts it on the left, with the text around it. Their addresses must be in `https`. The browser of whoever points at the chart loads them from there |  |
| `chart.map-density` | `value` | A numeric column: each hexagon then shows its average, instead of how many rows there are |  |
|  | `latitude` | The column with the latitude, in degrees. By default, the one named `lat` or `latitude` |  |
|  | `longitude` | The column with the longitude, in degrees. By default, the one named `lon`, `lng`, `long` or `longitude` |  |
|  | `scale` | How the shades follow the numbers. `LOG` is for a few very large values, next to which all the others would look the same. One of `LINEAR`, `LOG` | `LINEAR` |
|  | `shades` | The base color of the shades. One of `BLUE`, `ORANGE`, `GREEN`, `PINK`, `VIOLET`, `RED` | `BLUE` |
|  | `title` | The title of the chart |  |
| `chart.map-areas` | `borders` | The areas to show. One of `COUNTRIES`, `FRENCH_DEPARTMENTS` | `COUNTRIES` |
|  | `area` | The column that tells which area a row is about. For countries: a code of two or three letters, or the English name. For French departments: the number, such as `35` or `2A`, or the name. By default, the column with the most of them |  |
|  | `color` | The column to color by. By default, the first numeric column. Numbers are shown as shades. For other values, the three most frequent ones get a color and the rest are grouped |  |
|  | `scale` | How the shades follow the numbers. `LOG` is for a few very large values, next to which all the others would look the same. One of `LINEAR`, `LOG` | `LINEAR` |
|  | `shades` | The base color of the shades. One of `BLUE`, `ORANGE`, `GREEN`, `PINK`, `VIOLET`, `RED` | `BLUE` |
|  | `title` | The title of the chart |  |
|  | `tooltip` | The text shown on hover, in Markdown. Use `{name}` for a column, as in `**{name}**: {bikes} bikes`, or `{place.x}` for a nested field. By default, it lists the columns that are drawn |  |
|  | `tooltipImages` | Shows the images of `tooltip`, as in `![{name}]({photo})`, instead of links to them. `BLOCK` puts each one on a line of its own, and `LEFT` puts it on the left, with the text around it. Their addresses must be in `https`. The browser of whoever points at the chart loads them from there |  |
| `chart.map-links` | `fromLatitude` | The column with the latitude of the place where each link starts. By default, one named `from_lat` or similar |  |
|  | `fromLongitude` | The column with the longitude of the place where each link starts. By default, one named `from_lon` or similar |  |
|  | `toLatitude` | The column with the latitude of the place where each link ends. By default, one named `to_lat` or similar |  |
|  | `toLongitude` | The column with the longitude of the place where each link ends. By default, one named `to_lon` or similar |  |
|  | `size` | The column with the number that the width of the lines stands for. Rows without a number above 0 are left out. By default, the first numeric column that isn't a location. Without any, all lines are the same |  |
|  | `color` | The column to color by. Numbers are shown as shades. For other values, the three most frequent ones get a color and the rest are grouped |  |
|  | `shades` | The base color for numeric shades, or for everything when no color column is set. One of `BLUE`, `ORANGE`, `GREEN`, `PINK`, `VIOLET`, `RED` | `BLUE` |
|  | `title` | The title of the chart |  |
|  | `tooltip` | The text shown on hover, in Markdown. Use `{name}` for a column, as in `**{name}**: {bikes} bikes`, or `{place.x}` for a nested field. By default, it lists the columns that are drawn |  |
|  | `tooltipImages` | Shows the images of `tooltip`, as in `![{name}]({photo})`, instead of links to them. `BLOCK` puts each one on a line of its own, and `LEFT` puts it on the left, with the text around it. Their addresses must be in `https`. The browser of whoever points at the chart loads them from there |  |
| `chart.map-path` | `latitude` | The column with the latitude, in degrees. By default, the one named `lat` or `latitude` |  |
|  | `longitude` | The column with the longitude, in degrees. By default, the one named `lon`, `lng`, `long` or `longitude` |  |
|  | `color` | Draws a line for each value of this column, such as the bus that a row is about. The three with the most rows get a color and the rest are grouped. By default, all rows are one line |  |
|  | `shades` | The color of a single-color chart. One of `BLUE`, `ORANGE`, `GREEN`, `PINK`, `VIOLET`, `RED` | `BLUE` |
|  | `title` | The title of the chart |  |
|  | `tooltip` | The text shown on hover, in Markdown. Use `{name}` for a column, as in `**{name}**: {bikes} bikes`, or `{place.x}` for a nested field. By default, it lists the columns that are drawn |  |
|  | `tooltipImages` | Shows the images of `tooltip`, as in `![{name}]({photo})`, instead of links to them. `BLOCK` puts each one on a line of its own, and `LEFT` puts it on the left, with the text around it. Their addresses must be in `https`. The browser of whoever points at the chart loads them from there |  |
| `chart.network` | `from` | The column with what each link starts from. By default, the one named `from` or `source` |  |
|  | `to` | The column with what each link leads to. By default, the one named `to` or `target` |  |
|  | `fromName` | The column with the name to show for `from`, when that one has ids. By default, the one named after it, such as `from_name` |  |
|  | `toName` | The same, for `to` |  |
|  | `fromImage` | The column with the address of a picture of `from`, in `https`. By default, the one named after it, such as `from_image`. Without it, there are only dots |  |
|  | `toImage` | The same, for `to` |  |
|  | `link` | The column that tells what each link is, such as `father`. The three most frequent values get a color. By default, the one named `link_name` or `link` |  |
|  | `layout` | How the network is first drawn: `FREE` places linked things close to each other, `LEVELS` goes from left to right, and `CIRCLES` puts one of them in the middle. Anyone who looks at it can change it | `FREE` |
|  | `shades` | The base color. One of `BLUE`, `ORANGE`, `GREEN`, `PINK`, `VIOLET`, `RED` | `BLUE` |
|  | `title` | The title of the chart |  |
|  | `tooltip` | The text shown on hover, in Markdown. Use `{name}` for a column, as in `**{name}**: {bikes} bikes`, or `{place.x}` for a nested field. By default, it lists the columns that are drawn |  |
|  | `tooltipImages` | Shows the images of `tooltip`, as in `![{name}]({photo})`, instead of links to them. `BLOCK` puts each one on a line of its own, and `LEFT` puts it on the left, with the text around it. Their addresses must be in `https`. The browser of whoever points at the chart loads them from there |  |
