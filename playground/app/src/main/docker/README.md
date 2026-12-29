# Flow Playground

A small web application to build, run and schedule data flows, with the connectors of [noleme-flow-connectors](https://github.com/noleme/noleme-flow-connectors).

```
docker run -d --name flow-playground -p 127.0.0.1:8190:8190 -v flow-playground:/deployments/db noleme/flow-playground
```

Then open <http://localhost:8190>.

**Without a login, anyone who can open it is an admin**: keep `127.0.0.1` until you set one up.

* [Running it in Docker](https://github.com/noleme/noleme-flow-connectors/blob/master/doc/docker/README.md): settings, secrets, login, updates
* [Running it on Kubernetes](https://github.com/noleme/noleme-flow-connectors/blob/master/doc/kubernetes/README.md), with the Pulumi package `@noleme/flow-playground-pulumi`
* [What it does](https://github.com/noleme/noleme-flow-connectors/blob/master/doc/14-playground.md)

Tags: `0.11.0` for a version, `0.11` for its latest fixes, and `latest`. For amd64 and arm64.
