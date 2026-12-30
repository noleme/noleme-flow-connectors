# The Playground

The playground is a small web application to build, run and schedule [flows described in YAML](13-flow-files.md).
You can use it to try the connectors without writing Java, or as an example of what an application can do with `noleme-flow-connect-module`.

![A flow in the editor, with a selected step and the results of the last run](images/playground/editor.webp)

> 🚨 Flows run on the server, with its access to files, databases and the network. Whoever can write a flow can use all of it.
> By default there is no login, and the playground only listens on `localhost`: only the server itself can open it. To set it up for a team, [add a login](playground/team.md) first.

This page explains how to start it. The others cover the rest:

* [Building & Running Flows](playground/flows.md): the editor, the results of a run and the history
* [Schedules & APIs](playground/schedules-and-apis.md): flows that run by themselves, or that a program calls
* [Sharing a Flow](playground/sharing.md): as a file, or as a class in a Java project
* [Workspaces & Connections](playground/connections.md): how to reach your databases, stores and APIs
* [The Assistant](playground/assistant.md): an AI that writes and runs flows with you
* [The Demo Shop](playground/demo.md): what the samples do, and a page to see it
* [Steps & Settings](15-playground-steps.md): what to write in a step, with the charts and the maps
* [Modules](playground/modules.md): the available steps, and how to add your own
* [Setting Up a Playground for a Team](playground/team.md): the login, the roles and the API keys
* [Configuration](playground/configuration.md): all the settings of the server
* [Metrics](playground/metrics.md): following all the runs, with Prometheus and Grafana
* [Running it in Docker](docker/README.md)
* [Running it on Kubernetes](kubernetes/README.md), with Pulumi

## Getting Started

You need Java 27 (as `JAVA_HOME`) and Node 26:

```
cd playground
cp app/src/main/resources/application-dev.yaml.dist app/src/main/resources/application-dev.yaml     # the first time only
mvn     # the playground, in the dev mode of Quarkus
```

`application-dev.yaml` has [the settings of this server only](playground/configuration.md). Git ignores it.

Then open <http://localhost:8190>. You can also [run the playground itself in Docker](docker/README.md).

You start in the workspace *Default*, which is empty. Three others are full of samples:

* **Demo** has the daily jobs of a made-up shop: taking orders, refreshing prices, reporting the sales and so on. [The demo shop](playground/demo.md) presents them. It works offline, and needs nothing else.
* **Open data** has flows on public services: the weather, shared bikes, storms, earthquakes, exchange rates, Wikipedia or Wikidata. Many of them draw maps. It needs an internet connection, and no API key. `wikipedia-live-edits` also needs a Kafka broker of yours.
* **Agents** has flows that give what they read to [an AI agent](15-playground-steps.md#agents). To run them, add a connection of the type `agent` in the settings of the workspace, and call it `model`: the flows look for that name. The AI model in it is your choice, [from any provider](19-agent.md#in-a-file). Most are billed.

They come with the setting `playground.demo`, which is on in `application-dev.yaml`. Set it to `false` to start without them, and without the page of the demo shop.

### Where the Data Goes

The flows of *Demo* and *Open data* write to the database and the files of [the demo shop](playground/demo.md#what-is-behind-it). These are in the memory of the playground, and are gone when it stops.

Flows, runs and the results that you see in the pages are kept in `playground/playground.db`.

### Real Services

To try the connectors on real services, start those of `compose.yaml`, which needs Docker:

```
cd playground
docker compose up --wait
```

`application-dev.yaml` has their connections, for all workspaces except *Demo* and *Open data*, which have their own `shop` and `store`. They start with the same data, and keep what your flows write.

| Connection | What it is | How to look at it |
|---|---|---|
| `shop` | a PostgreSQL database | `localhost:5433`, database `shop`, user and password `playground` |
| `store`, `backup` | an S3-compatible store ([SeaweedFS](https://github.com/seaweedfs/seaweedfs)) | <http://localhost:8889/buckets/> in a browser, or `localhost:8334` with an S3 client, access key and secret key `playground` |
| `events` | a Kafka broker. Each flow reads a record once: its second run only finds newer ones | `localhost:9092` |

Two connections need no service: `folder` is the folder `playground/data` of the server, and `wikidata` reads [Wikidata](15-playground-steps.md#wikidata) over the internet.

`docker compose stop` stops the services and keeps their data. To start again from the data of the shop, use `docker compose down -v`, then `docker compose up --wait`.
