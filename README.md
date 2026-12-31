# Noleme Flow Connectors

[![Maven Build](https://github.com/noleme/noleme-flow-connectors/actions/workflows/maven-build.yml/badge.svg?branch=master)](https://github.com/noleme/noleme-flow-connectors/actions/workflows/maven-build.yml)
[![Maven Central Version](https://img.shields.io/maven-central/v/com.noleme/noleme-flow-connect-parent)](https://central.sonatype.com/artifact/com.noleme/noleme-flow-connect-parent)
[![Docker Image Version](https://img.shields.io/docker/v/noleme/flow-playground?label=docker)](https://hub.docker.com/r/noleme/flow-playground)
[![NPM Version](https://img.shields.io/npm/v/%40noleme%2Fflow-playground-pulumi)](https://www.npmjs.com/package/@noleme/flow-playground-pulumi)
![GitHub](https://img.shields.io/github/license/noleme/noleme-flow-connectors)
[![FOSSA Status](https://app.fossa.com/api/projects/git%2Bgithub.com%2Fnoleme%2Fnoleme-flow-connectors.svg?type=shield)](https://app.fossa.com/projects/git%2Bgithub.com%2Fnoleme%2Fnoleme-flow-connectors?ref=badge_shield)

This library provides ready-made steps for building [`noleme-flow`](https://github.com/noleme/noleme-flow) based ETLs: files, JSON, HTTP, S3, Kafka, SQL databases, tables, archives, websites, Wikidata and AI agents.

Flows are written in Java, or described in [YAML files](doc/13-flow-files.md). You can also draw and run them in [the playground](#the-playground), without writing code.

_Note: This library is considered as "in beta" and as such significant API changes may occur without prior warning._

## The Playground

**From a question to a running data flow, in one browser tab.** Connect your files, databases, APIs and topics, and see what comes out at each step.

[![The playground: a flow and its results, then its schedule and its API, a map, a network and the assistant](doc/images/playground/pitch.webp)](doc/14-playground.md)

* **Build** a flow as a graph or as YAML. Each one edits the other.
* **Run** it by hand, on [a schedule](doc/playground/schedules-and-apis.md), or as [an API](doc/playground/schedules-and-apis.md#calling-a-flow-from-a-program) that other programs call.
* **See** its results as tables, [charts, maps and networks](doc/15-playground-steps.md#charts).
* **Ask** [the assistant](doc/playground/assistant.md) to write a flow, run it or find out why it failed, with the AI model of your choice.
* **Keep** what you made: a flow is a text file, and can become [a class in your Java project](doc/playground/sharing.md#in-a-java-project).

Try it with Docker, with samples on public data:

```
docker run --rm -p 127.0.0.1:8190:8190 -e PLAYGROUND_DEMO=true noleme/flow-playground:0.11.0-rc.3
```

Then open <http://localhost:8190> and pick the workspace *Open data*. When it's time to share it, there is [a login with roles](doc/playground/team.md), and a setup for [Docker](doc/docker/README.md) and [Kubernetes](doc/kubernetes/README.md).

## I. Installation

The library requires Java 25+ and `noleme-flow` 0.21+.
Each connector is a library of its own. To use one, add the following to your `pom.xml`:

```xml
<dependency>
    <groupId>com.noleme</groupId>
    <artifactId>noleme-flow-connect-commons</artifactId>
    <version>0.10</version>
</dependency>
```

If you need to stay on an older JDK, the `0.8.x` versions work with Java 11 and `noleme-flow` 0.18.

## II. Notes on Structure and Design

| library | what it is for |
|---|---|
| [`noleme-flow-connect-commons`](doc/02-commons.md) | files, JSON and other formats, text, gzip, HTTP, `Generator` implementations |
| [`noleme-flow-connect-s3`](doc/03-s3.md) | the objects of Amazon S3, and of compatible stores |
| [`noleme-flow-connect-kafka`](doc/04-kafka.md) | reading topics as streams, and sending records |
| [`noleme-flow-connect-jdbc`](doc/05-jdbc.md) | querying and writing SQL databases |
| [`noleme-flow-connect-tablesaw`](doc/06-tablesaw.md) | tables, with [Tablesaw](https://github.com/jtablesaw/tablesaw) |
| [`noleme-flow-connect-dflib`](doc/10-dflib.md) | tables, with [DFLib](https://dflib.org) |
| [`noleme-flow-connect-archive`](doc/07-archive.md) | the files of a tar or a zip |
| [`noleme-flow-connect-crawl`](doc/17-crawl.md) | the pages of a website, and what is in them |
| [`noleme-flow-connect-wikidata`](doc/18-wikidata.md) | facts from [Wikidata](https://www.wikidata.org) |
| [`noleme-flow-connect-agent`](doc/19-agent.md) | AI agents that read, sum up and extract, with the model of your choice |
| [`noleme-flow-connect-micrometer`](doc/11-micrometer.md) | the metrics of a flow, with [Micrometer](https://micrometer.io) |
| [`noleme-flow-connect-resilience4j`](doc/12-resilience.md) | retries, time limits and circuit breakers, with [resilience4j](https://resilience4j.readme.io) |
| [`noleme-flow-connect-module`](doc/13-flow-files.md) | flows described in a YAML or a JSON file, with the steps of the other libraries |

Connectors have two layers:

* steps, which do one thing each and are combined by your flow
* slices, small assemblies of these steps for what many flows need and is easy to get wrong

More details on this in the [first section](doc/01-principles.md) of the documentation.

## III. Usage

Most of the syntax actually comes from `noleme-flow`, so it is a good idea to start by having a look at it [there](https://github.com/noleme/noleme-flow).

Let us say we have a CSV with the orders of a shop:

```csv
id,customer,amount
1,ada,1500
2,bob,200
3,ada,2000
```

Below is a flow that reads it, computes the total for each customer, and writes them to another file:

```java
static Recipient<Path> report(Path orders, Path totals)
{
    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG))) // the other columns are strings
        .pipe(table -> table.summarize("amount", sum).by("customer"))
        .pipe(sums -> Table.create(
            sums.column("customer"),
            sums.doubleColumn("Sum [amount]").asLongColumn().setName("total") // Tablesaw's sums are doubles
        ))
        .pipe(sums -> sums.sortDescendingOn("total"))
        .pipe(FlowTablesaw.writeCsv())
        .join(Flow.from(() -> totals), FlowFile.write())
        .collect()
    ;
}
```

We can run it like any other flow:

```java
var totals = report(Path.of("orders.csv"), Path.of("totals.csv"));
Flow.createPipeline(totals).run();
```

After which `totals.csv` contains:

```csv
customer,total
ada,3500
bob,200
```

Replacing the first and the last step is all it takes for reading from S3 or from an API instead, or for writing to a database.

The same flow can also be in a file, with [`noleme-flow-connect-module`](doc/13-flow-files.md):

```yaml
connections:
  shop: { type: files, config: { path: /data/shop } }

steps:
  name:    { type: flow.text, config: { text: orders.csv } }
  file:    { type: files.read, in: name }
  orders:  { type: dflib.read-csv, in: file, config: { columns: [{ name: amount, type: INTEGER }] } }
  totals:  { type: dflib.query, in: orders, config: { by: [customer], values: "customer, sum(long(amount)) as total", sort: long(total) desc } }
  csv:     { type: dflib.write-csv, in: totals }
  target:  { type: flow.text, config: { text: totals.csv } }
  written: { type: files.write, in: [csv, target] }
```

All the examples of the documentation can be found in the [`samples`](samples/src/main/java/com/noleme/flow/connect/samples) module, where they are run by tests.

## IV. Documentation

### Principles

What all modules have in common is described in the [principles](doc/01-principles.md):

* [Opening, Streaming, Joining](doc/01-principles.md#opening-streaming-joining)
* [How Much an Item Should Hold](doc/01-principles.md#how-much-an-item-should-hold)
* [Slices](doc/01-principles.md#slices)
* [Steps by Name](doc/01-principles.md#steps-by-name)
* [When Something Fails](doc/01-principles.md#when-something-fails)

### Connectors

Each connector has its own page, with its steps, its settings and what can go wrong:

* [Files, JSON, Text & HTTP](doc/02-commons.md)
* [S3](doc/03-s3.md)
* [Kafka](doc/04-kafka.md)
* [SQL Databases](doc/05-jdbc.md)
* [Tables with Tablesaw](doc/06-tablesaw.md)
* [Tables with DFLib](doc/10-dflib.md)
* [Archives](doc/07-archive.md)
* [Crawling a Website](doc/17-crawl.md)
* [Wikidata](doc/18-wikidata.md)
* [Agents](doc/19-agent.md)
* [Metrics with Micrometer](doc/11-micrometer.md)
* [Retries & Time Limits](doc/12-resilience.md)

### Flows in Files

* [Flows in Files](doc/13-flow-files.md)
  * [Several Flows](doc/13-flow-files.md#several-flows)
  * [Following a Run](doc/13-flow-files.md#following-a-run)
  * [Secrets](doc/13-flow-files.md#secrets)
  * [Your Own Steps](doc/13-flow-files.md#your-own-steps)
* [All the Steps, Settings and Connections](doc/16-all-steps.md)

### Playground

A small web application to build, run and schedule flows, from this repository:

* [Getting Started](doc/14-playground.md)
* [Building & Running Flows](doc/playground/flows.md)
* [Schedules & APIs](doc/playground/schedules-and-apis.md)
* [Sharing a Flow](doc/playground/sharing.md)
  * [As a File](doc/playground/sharing.md#as-a-file)
  * [In a Java Project](doc/playground/sharing.md#in-a-java-project)
* [Workspaces & Connections](doc/playground/connections.md)
* [The Assistant](doc/playground/assistant.md)
* [The Demo Shop](doc/playground/demo.md)
* [Steps & Settings](doc/15-playground-steps.md)
  * [Charts, Maps & Networks](doc/15-playground-steps.md#charts)
  * [Wikidata](doc/15-playground-steps.md#wikidata)
  * [Crawling a Website](doc/15-playground-steps.md#crawling-a-website)
* [Modules](doc/playground/modules.md)
* [Setting Up a Playground for a Team](doc/playground/team.md)
* [Configuration](doc/playground/configuration.md)
* [Metrics](doc/playground/metrics.md)
* [Running it in Docker](doc/docker/README.md)
* [Running it on Kubernetes](doc/kubernetes/README.md)

### Recipes

Examples which [combine several connectors](doc/08-combining.md):

* [From a Bucket to a Database](doc/08-combining.md#from-a-bucket-to-a-database)
* [From a Database to a Bucket](doc/08-combining.md#from-a-database-to-a-bucket)
* [Keeping What an API Returned](doc/08-combining.md#keeping-what-an-api-returned)
* [An Endless Topic into Objects](doc/08-combining.md#an-endless-topic-into-objects)
* [A Website Read by an Agent](doc/08-combining.md#a-website-read-by-an-agent)
* [Testing a Flow](doc/08-combining.md#testing-a-flow)

### Migration

* [Migrating from 0.12](doc/21-from-0.12.md)
* [Migrating from 0.10](doc/20-from-0.10.md)
* [Migrating from 0.8](doc/09-from-0.8.md)

## V. Dev Installation

This project will require you to have the following:

* Java 25+
* Git (versioning)
* Maven (dependency resolving, publishing and packaging)

## License
[![FOSSA Status](https://app.fossa.com/api/projects/git%2Bgithub.com%2Fnoleme%2Fnoleme-flow-connectors.svg?type=large)](https://app.fossa.com/projects/git%2Bgithub.com%2Fnoleme%2Fnoleme-flow-connectors?ref=badge_large)
