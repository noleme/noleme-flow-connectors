# Flow playground

A small web application to build, run and schedule flows described in YAML. A release publishes [its image and its Pulumi package](../doc/kubernetes/RELEASING.md).

**[The documentation](../doc/14-playground.md) explains how to use it.** This page is for working on its code.

    cp app/src/main/resources/application-dev.yaml.dist app/src/main/resources/application-dev.yaml     # the first time: your own settings
    mvn                          # starts the playground on http://localhost:8190, in the dev mode of Quarkus
    docker compose up --wait     # only to try the connectors on real services: PostgreSQL, an S3-compatible store and Kafka

Reload the page to see your changes, whether to the server, the page or the connectors.

It needs Java 27, as `JAVA_HOME`, and Node 26. The services need Docker. It can also [run in Docker itself](../doc/docker/README.md).

## Layout

- `../module`: the library that turns YAML or JSON into the nodes of noleme-flow. Its `package-info.java` describes its packages, and `FlowTypes` is where it starts.
- `compose.yaml` and `services`: what the flows read and write, with the data it starts with, and the [dashboards](../doc/playground/metrics.md) of Grafana. `data` is the folder that they share.
- `app`: the application, on Quarkus.
  - `api`: the HTTP resources. `api.mcp` has the same operations as tools for agents, and `api.access` is who can use them.
  - `engine`: flows, runs, schedules, flows that are APIs, workspaces, people and their roles, the assistant, and the modules of the folder `custom-modules` (`engine.library`). `PlaygroundConfig` puts them together.
  - `module`: the modules that only the playground has, `chart` and `shop`, with a package each.
  - `storage`: the database, in SQL that both SQLite and PostgreSQL run.
  - `sample`: the flows that the configuration names, which a start reads. `sample.demo` is only for them, and only there with `playground.demo`: the made-up shop, with its page, its database and its files in memory, and the API and the website of its partner.
  - `src/main/resources`: the `flows` that the playground comes with, with a directory for each set, the database migrations and `application.yaml`. `application-dev.yaml` has the settings of one developer: git ignores it, and `application-dev.yaml.dist` is what it starts as.
  - `src/main/webui`: the page, in Vue.
  - `src/main/docker`: the image. It only has what Maven packaged, which `.dockerignore` lets through. Its `README.md` is the page on Docker Hub.
  - `src/main/pulumi`: the package that deploys the image to Kubernetes. `components/args` has a pair of files for each part of the arguments: what they are, and what they become for the application.

## Tests

    mvn test                                             # on both databases, without Docker: SampleWorld stands for the services, with the same data
    cd app/src/main/webui && npm test                    # the page's own logic
    cd app/src/main/pulumi && npm test                   # what the package deploys

`ConnectorsTest` runs the steps in small flows, without the server. `CustomModulesTest` compiles modules, and loads them from a folder.

## Adding Things

- **A step** goes in the `FlowModule` of its connector, such as `dflib/.../module`. The page learns everything about it from there: its name, its settings, its color and its pictogram. Neither the page nor the engine has code for a particular module.
- **A module** is declared in the `META-INF/services` of its library. The playground finds it as soon as it depends on the library, or when its JAR is in [the folder `custom-modules`](../doc/playground/modules.md#your-own-modules).
- **A blueprint** is a YAML file of `flows/blueprints`, listed under `playground.blueprints` in `application.yaml`. **A sample** is a YAML file too, listed under one of `playground.workspaces`. A start creates the workspaces that are enabled and aren't there yet.
- **A theme** is ten colors for each mode in `themes.css`. `theme.css` derives the others, and a test checks that each theme is readable.

These interfaces have one implementation per place or provider. To add another, write it and choose it in `PlaygroundConfig`:

| Interface | What it does | Implementations |
| --- | --- | --- |
| `ValueStore` | keeps the results of runs, and tells how much of a value it accepts | `SqlValueStore`: 200 items per list, and 1 MB per value |
| `MeasureStore` | keeps metrics and timelines | `SqlMeasureStore` |
| `Assistant` | answers in the chat | `ModelAssistant`, with any model of [the agent connector](../doc/19-agent.md) |

## How Runs Work

- `Scheduler` starts every run. Up to `playground.scheduler.max-concurrent-runs` run at the same time, and the others wait. Schedules have places of their own, so that many manual runs don't hold them back. Flows that are always active don't count. `Scheduler.resize` changes the number of places while runs go on, and `AppSettingStore` keeps it for the next starts, in the table `app_settings`. It then replaces the configuration.
- `Run` follows a single run, from its start to what the database keeps of it. When the database doesn't answer, it tries again until it does.
- `Meters` measures one run, for the page. `ServerMeters` measures them all, for Prometheus, and has the names of all the metrics of the playground. `DashboardsTest` checks that what the dashboards ask for exists.
- When the server stops, the runs in progress are lost. The ones that were waiting run at the next start. Calls to an API get a 503 first: `quarkus.shutdown.delay` leaves the time for that, since Quarkus closes the connections before the `ShutdownEvent`. Every minute, `Scheduler.takeOver` looks for runs that nothing follows.
- `Schedules` looks for due turns every second. The next turn of a schedule is stored in the database, and moves on in the same transaction that asks for the run, so a turn is neither lost nor run twice.
- A call to a flow that is an API doesn't take a place of `Scheduler`: `Endpoints` counts the calls. `ReadyFlows` keeps each flow checked, with its connections open, in a Caffeine cache. An entry is made again when the flow, one that it uses or its workspace has another version, and its connections close once the last call that uses them is over.
- Whether a flow ends can't be told from its steps alone, since a source is only over when it says so. `NodeType.ofEndlessStream` is how a connector declares that a step never does. The time limit of calls stops the others. A step that doesn't stop then keeps its place until it's done, but its caller has an answer a second later.
- `${key}` is replaced before the settings of a step are read, so modules have nothing to do to support inputs. A step can take the inputs of a text apart with `@InputsOf`, as SQL does. Variables such as `${now.date}` are replaced at the same time. A run keeps the moment it's for in `activations.moment`, so that one that waited, or that a new start of the server resumes, still has the same date. The modules declare variables, and any bean that implements `VariableProvider` adds one: `VariableRegistry` has them all.

## Security

The server only listens on `localhost` (in Docker, `compose.yaml` only publishes its port there), and refuses requests from other sites open in the browser. That is all there is without a login.
[A login](../doc/playground/team.md) is optional, with `quarkus-oidc`. In `api.access`, `Gate` lets in who has a role, and each resource asks `Access` what this person can do in the workspace. `ApiKeyRequests` does the same for API keys, whose `Grants` are a part of those of their owner. `LoginTest` tries every endpoint as each kind of person: a new one fails the test until it says who can use it.
The assistant's `claude` command runs without its file and shell tools, and without the settings, plugins and MCP servers of its user: it only has the web and the tools of the playground.
The modules of `custom-modules` aren't sandboxed: each has a class loader of its own, so that its libraries don't clash with others, but can do whatever the playground can.
