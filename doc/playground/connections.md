# Workspaces & Connections

A workspace groups flows with the connections they share. The menu in the header switches between workspaces, creates new ones and opens the settings of the current one.
Every workspace can also use the flows and the connections of *Default*.

To move a flow to another workspace, use the menu next to its title. It keeps its versions and its runs.
The name of a flow is unique across all workspaces, since other flows use it.

A connection tells a step where to read or write: a database, an object store, an HTTP server, a Kafka cluster or a folder.
You can define it:

* **for a single flow**, in its *Connections* tab
* **for a workspace**, in its settings
* **for all workspaces**, in the settings of the *Default* workspace
* **when the playground starts**, in its [configuration](#provisioned-connections)

![A connection of a workspace, to a database whose password is a secret](../images/playground/connections.webp)

In the file of a flow, connections look like this:

```yaml
connections:
  backup:
    type: s3
    config: { endpoint: "https://store.example.com", accessKey: { secret: STORE_KEY }, secretKey: { secret: STORE_SECRET } }
```

If several connections have the same name, the first one in this list is used. For example, a workspace can have its own `store`.

A step only needs to name its connection when there are several of the same type.

> 💡 Name it anyway in the flows you keep, as in `connection: shop`. Otherwise, they stop working when someone adds a second database to their workspace: the playground doesn't guess which one to write to.

Passwords and keys never go in a flow, which only has the name of a secret. For `STORE_KEY`, set the environment variable `PLAYGROUND_SECRET_STORE_KEY`, or create the file `secrets/STORE_KEY`.

### A Webhook

Whoever knows the address of a webhook can post there, so it is a secret too. `http.send` then needs no path:

```yaml
connections:
  chat: { type: http, config: { address: { secret: CHAT_WEBHOOK } } }
steps:
  message: { type: flow.text, config: { text: '{ "text": "The report is ready" }' } }
  said:    { type: http.send, connection: chat, in: message }
```

The address isn't in the errors of a run: they only tell its server.

## Connection Settings

| Type | How it signs in | Other settings |
|---|---|---|
| `jdbc` | `user` and `password` | `maxConnections`, `timeout`, and `initialSql` to run on each new connection. Settings of the driver go in the `url`, such as `?sslmode=require` |
| `s3` | `accessKey` and `secretKey`, with a `sessionToken` for temporary keys | `endpoint`, `region` and `timeout` |
| `http` | a `token`, a `login`, or a `key` in a header of its own. For a webhook, `address` in place of `base`: a base address that is a secret | `base`, `headers`, `accept`, `agent` and `timeout` |
| `kafka` | a `login` (PLAIN or SCRAM), or the client's own certificate | `tls`, `certificates`, `timeout`, `compression` and `clientId` |
| `files` | | `path` |
| `wikidata` | | the `language` of the names, an `agent` that tells how to contact you, `timeout`, and [a few limits](../18-wikidata.md#settings). For another server than Wikidata's, `queries` and `search` |
| `agent` | a `key`. Claude Code and your own servers can do without one | the `model`: its `provider`, its `name`, and [what that provider takes](../19-agent.md#in-a-file). The MCP `servers` that agents can use |

Each setting is described in [All the Steps](../16-all-steps.md), such as those of [`s3`](../16-all-steps.md#connections-of-s3), and in the form of the connection.

For Kafka, each step sets how it reads its topic: with which consumer `group`, from the oldest or the latest records (`start`), and how many at most in a run (`limit`):

```yaml
steps:
  orders:
    type: kafka.available
    connection: events
    config: { topic: visits, group: my-totals, start: LATEST, limit: 1000 }
```

Kafka remembers what each group has read. Give each flow its own group. Flows that share one also share the records, so each only gets some of them.

## Provisioned Connections

The connections to the services of `compose.yaml` are set in `application-dev.yaml`. All workspaces can use them, and the pages show them with a lock: they can't be changed there.

To add your own, create `playground/config/application.yaml`. A connection has a type and a config, as in a flow:

```yaml
playground:
  connections:
    warehouse:
      type: jdbc
      config: { url: "jdbc:postgresql://warehouse.example.com/sales", user: reader, password: { secret: WAREHOUSE_PASSWORD } }
```

Then restart the playground. Mistakes are shown with the connection, in the settings of any workspace.

If a connection already exists, this file only replaces the settings that it mentions. For example, this makes `shop` reach another database, with the same user and password:

```yaml
playground:
  connections:
    shop:
      config: { url: "jdbc:postgresql://localhost:5432/my-shop" }
```

The same works with a system property, such as `-Dplayground.connections.shop.config.url=...`.

## Provisioned Flows

The same file can describe workspaces with their flows. Each flow is a YAML file, with a path relative to the folder `playground`. The flow is named after its file:

```yaml
playground:
  workspaces:
    finance:
      name: Finance
      description: Monthly reports
      badge: bank
      connections: config/flows/finance-connections.yml
      flows:
        - config/flows/invoices.yml
        - config/flows/monthly-report.yml
```

The playground creates the workspace at its next start, if there is none with this id. After that, it's like any other: change its flows in the page, as the files aren't read again.

* `badge` is optional: one or two letters, or the name of a pictogram. A color can follow, as in `bank:teal`: `blue`, `teal`, `green`, `ochre`, `orange`, `red`, `pink` or `violet`.
* `connections` is optional: a file with the connections that only this workspace has, under `connections:` as in a flow.
* `enabled: false` leaves a workspace out.
* `everyone: true` makes everyone who signs in an operator of the workspace. Otherwise, only admins and [members](team.md) can open it.

The blueprints of the home page are a list too, `playground.blueprints`, where each one has a `title` and a `file`. Your list replaces the one that the playground comes with: to keep some of its blueprints, list them too. They are in [`application.yaml`](/playground/app/src/main/resources/application.yaml).
