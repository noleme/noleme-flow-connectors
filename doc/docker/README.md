# The Playground in Docker

[The playground](../14-playground.md) is a small web application to build, run and schedule data flows.
This page explains how to run it in a container, from the image [`noleme/flow-playground`](https://hub.docker.com/r/noleme/flow-playground). For a cluster, see [The Playground on Kubernetes](../kubernetes/README.md).

> 🚨 Without [a login](#login), anyone who can open the playground is an admin: their flows can use every file, database and network that the container has access to.
> Until you set one up, publish the port as `127.0.0.1:8190:8190`, so that only the server itself can open it. With `8190:8190`, Docker opens it to the whole network.
> The log warns about this at each start without a login, even when the port is published safely: the container can't tell.

## How to Run

### With Real Services

`playground/compose.yaml` starts the playground with a PostgreSQL database, an S3-compatible store and a Kafka broker, [to try the connectors on](../14-playground.md#real-services). [Package the application](#building-the-image) with Maven first, then:

```
cd playground
docker compose --profile playground up --build --wait
```

Then open <http://localhost:8190>. If the playground already runs on the same server without Docker, stop it first: they use the same port.

`--build` rebuilds the image from what Maven packaged last, so run Maven first when the code changes.

```
docker compose --profile playground stop         # stops it all, and keeps the flows and their data
docker compose --profile playground down -v      # stops it all, and deletes the flows and their data
```

> 💡 Keep `--profile playground` in every command. Without it, they only act on the services, and leave the playground as it is.

### By Itself

```
docker run -d --name flow-playground -p 127.0.0.1:8190:8190 -v flow-playground:/deployments/db noleme/flow-playground:0.11.0-rc.3
```

Then open <http://localhost:8190>. The volume keeps the flows and their runs when the container is replaced.

To use your own [settings, secrets and modules](#files), run it from a folder that has them, and add a volume for the files that flows write:

```
docker run -d --name flow-playground -p 127.0.0.1:8190:8190 \
  -v flow-playground:/deployments/db \
  -v flow-playground-data:/deployments/data \
  -v "$PWD/config:/deployments/config:ro" \
  -v "$PWD/secrets:/deployments/secrets:ro" \
  -v "$PWD/custom-modules:/deployments/custom-modules:ro" \
  noleme/flow-playground:0.11.0-rc.3
```

`-e PLAYGROUND_DEMO=true` adds [the samples](../14-playground.md#getting-started), but not the services that most of them use. Without these services, start with *Open data*: `velib-now`, `weather-of-the-towns`, `exchange-rates-by-month`, `largest-cities`, `life-expectancy`, `born-and-died`, `storms-of-a-year` and `who-influenced-whom` only need an internet connection.

### Reaching the Server from a Flow

In a connection, `localhost` is the container itself. To reach a database that runs on the same server without Docker, use `host.docker.internal`.
Docker Desktop knows this name. On Linux, add `--add-host host.docker.internal:host-gateway` to `docker run`, and check that the database listens on more than `localhost`.

### On Linux

With `compose.yaml`, flows write in `playground/data`, which belongs to you, while the container runs as the user 185. Run it as yourself instead. Also create the folders that it reads: otherwise, Docker creates them as root, and you can't add files there.

```
mkdir -p config custom-modules secrets
echo "PLAYGROUND_USER=$(id -u):0" >> .env
docker compose --profile playground up --build --wait
```

Do it before the first start: a user can't change the database that another one created.

### Updating

Get the new image with `docker pull noleme/flow-playground:0.11.0-rc.3`, or [build it](#building-the-image) again for `compose.yaml`, then replace the container. The new version updates the database when it starts, and an older version may not be able to read it afterwards: make a copy first, while the playground is stopped.

```
docker stop flow-playground
docker run --rm -v flow-playground:/db -v "$PWD:/copy" alpine tar czf /copy/playground-db.tar.gz -C /db .
docker rm flow-playground
```

Then use the same `docker run` command as the first time. With `compose.yaml`, the volume is `flow-playground_playground-db`, and `up --build --wait` replaces the container.

### When Something Goes Wrong

`docker logs flow-playground` shows the log, and `docker exec flow-playground wget -q -O - http://127.0.0.1:9190/q/health/ready` tells whether it reaches its database. With `compose.yaml`, it's `docker compose --profile playground logs playground`.

## Configuration

### Files

| In the container | What it is | With `compose.yaml` |
|---|---|---|
| `/deployments/db` | the database of the playground: flows, runs and their results | the volume `playground-db` |
| `/deployments/data` | the folder of the connection `folder` | `playground/data` |
| `/deployments/config/application.yaml` | [your settings](../playground/configuration.md) and [your connections](../playground/connections.md#provisioned-connections) | `playground/config/application.yaml` |
| `/deployments/secrets` | [your secrets](../playground/connections.md), with a file for each | `playground/secrets` |
| `/deployments/custom-modules` | [your own modules](../playground/modules.md#your-own-modules) | `playground/custom-modules` |

The playground reads its settings and its modules when it starts. After changing these files, restart it: `docker compose --profile playground restart playground`, or `docker restart flow-playground`.

### Environment Variables

| Variable | What it does |
|---|---|
| `TZ` | the time zone of schedules and dates, such as `Europe/Paris`. UTC by default |
| `PLAYGROUND_DATABASE` | `sqlite` (the default) or `postgresql`, to store flows and runs in the PostgreSQL of the services. With `docker run`, also [give the address of the database](../playground/configuration.md) |
| `PLAYGROUND_DEMO` | whether to start with [the samples](../14-playground.md#getting-started). `compose.yaml` turns them on, and `docker run` doesn't. With a login, everyone who signs in can open them |
| `PLAYGROUND_CHAT_MODEL` | the model of [the assistant](#the-assistant): `anthropic` by default, or the name of one that you describe |
| `ANTHROPIC_API_KEY`, `OPENAI_API_KEY` | the API key for that model, depending on its provider |
| `PLAYGROUND_LOGIN_SECRET` | the secret of [the login](#login) |
| `JAVA_OPTS` | options for Java, such as `-Xmx2g`. Only with `docker run` |

With `docker run`, use `-e`. With `compose.yaml`, write them in `playground/.env`, which git ignores:

```
TZ=Europe/Paris
```

A restart isn't enough for a change in `.env`: use `docker compose --profile playground up --wait`, which replaces the container.

Any other setting can go in `config/application.yaml`. With `docker run`, it can also be a variable, such as `-e PLAYGROUND_SCHEDULER_TIMEOUT=2H`.

### Login

[The login](../playground/team.md#setting-up-the-login) has the same settings as without Docker, in `config/application.yaml`. The secret can go in `.env`.

To make the playground available on the network, put it behind a reverse proxy, with the variables of [that page](../playground/team.md#setting-up-the-login). `PLAYGROUND_HOSTS` is required: requests to a name that it doesn't list are refused. `QUARKUS_HTTP_HOST` is already set in the image. `compose.yaml` doesn't pass these variables on: set `playground.hosts` and `quarkus.http.proxy.proxy-address-forwarding` in `config/application.yaml` instead.

To try it with the Keycloak of `compose.yaml`, use [its settings](../playground/team.md#trying-it-locally) with `server: http://keycloak:8080/realms/playground`, which is its address inside Docker. Then start both:

```
docker compose --profile playground --profile login up --build --wait
```

### The Assistant

The assistant needs a model, from [the provider of your choice](../playground/assistant.md#choosing-the-model). Everything else works without one.

* **Anthropic** is ready to use: set `ANTHROPIC_API_KEY`.
* **For OpenAI, Mistral, Ollama and others**, describe the model in `config/application.yaml`, then give its name to `PLAYGROUND_CHAT_MODEL`. The image already sets this variable, so `playground.chat.model` has no effect in the file.

`compose.yaml` passes on the two variables above. For the key of another provider, create a file in `secrets`, such as `secrets/MISTRAL_API_KEY`.
An Ollama that runs on the same server without Docker is at `http://host.docker.internal:11434/v1`. The image doesn't have the `claude` command, so `claude-code` doesn't work there.

[Your own agent](../playground/assistant.md#using-your-own-agent) connects to the playground at the same address as without Docker.

## Building the Image

`compose.yaml` runs an image that you build from this repository. You also need to build it to try a change in the code.

Maven packages the application, and the image adds a Java 27 runtime to it. You need Java 27 (as `JAVA_HOME`), Node 26 and Docker:

```
cd playground
mvn package -DskipTests -pl app -am
docker build -f app/src/main/docker/Dockerfile.jvm -t flow-playground app
```

To build it for another processor, add `--platform linux/amd64` or `--platform linux/arm64`.
