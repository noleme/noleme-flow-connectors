# Configuration

The settings and their defaults are in `playground/app/src/main/resources/application.yaml`. You can change them in these places. When a setting is in several of them, the first one in this list wins:

* an environment variable, such as `PLAYGROUND_SCHEDULER_TIMEOUT`
* `playground/config/application.yaml`, wherever the playground runs
* `application-dev.yaml`, next to `application.yaml`: for what only concerns this server. The dev mode of Quarkus reads it, and so does any other start with `QUARKUS_PROFILE=dev`

Git ignores the last two. `application-dev.yaml.dist` is the template for `application-dev.yaml`: when it changes, copy the changes into yours.

| Setting | What it does |
|---|---|
| `playground.database` | `sqlite` (the default) or `postgresql` |
| `playground.database-file` | the file of `sqlite`, `playground.db` by default |
| `playground.demo` | whether to add the workspaces of [the samples](../14-playground.md#getting-started), [the demo shop](demo.md), which anyone who reaches the playground can open and write to, and [the module `shop`](modules.md). Off by default, and on in `application-dev.yaml` and `compose.yaml` |
| `playground.login` | who can use the playground: see [Setting Up a Playground for a Team](team.md) |
| `playground.login.keys.max-validity` | how long an API key can work, at most: `365D` by default |
| `quarkus.management.port` | the port of the health (`/q/health/ready`) and of the metrics for Prometheus (`/q/metrics`): `9190` by default. It has no login, and only listens on `localhost` unless `quarkus.management.host` says otherwise |
| `playground.hosts` | the host names that the playground answers to. Requests to any other name are refused |
| `playground.modules.NAME.enabled` | `false` turns a module off |
| `playground.modules.chart.map.tiles` | where maps come from. OpenStreetMap by default, which can then tell which area you look at |
| `playground.custom-modules` | the folder of [your own modules](modules.md#your-own-modules), `custom-modules` by default |
| `playground.connections.NAME` | a [connection](connections.md#provisioned-connections) for all workspaces |
| `playground.workspaces.ID` | a workspace to start with, and [its flows](connections.md#provisioned-flows) |
| `playground.blueprints` | the flows of the home page |
| `playground.secrets.directory` | the folder of secrets, `secrets` by default |
| `playground.services.NAME` | where the services of `compose.yaml` are: `store`, `postgresql` and `kafka`. Only used by `application-dev.yaml` |
| `playground.settings` | a file with more settings. `compose.yaml` has it read `application-dev.yaml.dist`, for its connections |
| `playground.scheduler.max-concurrent-runs` | how many of the runs that people start go on at the same time. The others wait for their turn |
| `playground.scheduler.max-concurrent-scheduled-runs` | the same for the runs that schedules start. Limits saved under *Run limits* replace both settings |
| `playground.scheduler.timeout` | the time limit of a run |
| `playground.scheduler.end-timeout` | how long a flow that is always active has to complete what it took, once its schedule is changed, paused or removed: `30S` by default. It is stopped then |
| `playground.history.max-runs` | how many runs are kept for each flow: 1,000 by default. Runs that people start, runs of its schedule and calls are counted separately |
| `playground.history.cleaning-interval` | how often older runs are deleted: every 10 seconds by default |
| `playground.scheduler.restart-delay`, `restart-max-delay` | how long a flow that is always active waits before it restarts. The wait doubles after each failure, up to the second setting |
| `playground.endpoints.timeout` | how long a call to a flow can take: `30S` by default |
| `playground.endpoints.max-concurrent-calls` | how many calls run at the same time. The others are told to try again |
| `playground.endpoints.idle-timeout` | how long a flow stays ready after its last call, with its connections open: `1H` by default |
| `playground.endpoints.cache-max-bytes` | how much memory [cached answers](schedules-and-apis.md#caching-the-answers) can take: about 100 MB by default. The least used ones go first |
| `playground.flows.max-parallelism` | how many values a step can process at the same time, at most |
| `playground.history.max-items`, `max-bytes` | how much is kept of each value that a run collects: items of a list or rows of a table, and bytes |
| `playground.history.metrics-retention` | how long metrics and timelines are kept |
| `playground.chat.model` | the model that answers in the chat: `claude-code`, `anthropic`, or one that you describe, [from any provider](assistant.md#choosing-the-model) |
| `playground.chat.models.NAME` | how to reach a model, with the settings of the `model` of an `agent` connection |
| `playground.chat.effort` | how much the model thinks before it answers, from `low` to `max`. If empty, the model uses its own default |
| `playground.chat.max-tokens` | how much the model can write at a time |
| `playground.chat.timeout` | the time limit of an answer |
| `playground.chat.idle-timeout` | how long a chat is kept after its last use: a day by default |

To store flows and runs in PostgreSQL rather than in a file:

```
PLAYGROUND_DATABASE=postgresql mvn
```

This uses the database `playground` of the services. For another one, set `QUARKUS_DATASOURCE_POSTGRESQL_JDBC_URL`, `QUARKUS_DATASOURCE_POSTGRESQL_USERNAME` and `QUARKUS_DATASOURCE_POSTGRESQL_PASSWORD`.
Tables are created at the first start. Only one playground can use a database at a time.

To change the code of the playground, see [its own README](../../playground/README.md).
