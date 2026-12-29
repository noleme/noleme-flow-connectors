# Metrics of the Playground

The *Metrics* tab of a run tells where that run spent its time. To follow all the runs over weeks, the playground also gives its metrics to [Prometheus](https://prometheus.io), and comes with two dashboards for [Grafana](https://grafana.com).

## Trying It Locally

```
cd playground
docker compose --profile metrics up --wait
```

Then open <http://localhost:3000>. The dashboards appear at once, without signing in, and fill up as flows run. Prometheus is at <http://localhost:9090>, and keeps 14 days.

It works whether the playground runs with `mvn` or in Docker. In Docker, add `--profile playground` to the command. On Linux, with `mvn`, the playground also has to listen on the network of Docker:

```
export QUARKUS_MANAGEMENT_HOST=$(docker network inspect bridge -f '{{(index .IPAM.Config 0).Gateway}}')
mvn
```

To change a dashboard, sign in to Grafana as `admin`, with the password `admin`. Then export it to `playground/services/grafana/dashboards`: what you save in the page is lost with the container.

## The Dashboards

### Playground Activity

Whether the playground is healthy, what runs, whether schedules are on time, and how fast the API and the flows answer.

![Two weeks of activity: the figures at the top tell whether the playground is healthy, and the charts how many runs ended and how long they took](../images/playground/metrics-activity.webp)

Further down, *Slowest flows* and *Flows that fail* tell where to look first. Click a flow there to open its own dashboard.

![The slowest flows, those that fail, and the schedules](../images/playground/metrics-flows.webp)

### Playground Flow

Choose a flow to see its runs, its slowest steps and its failures. Here, a source that didn't answer for two hours made the runs fail, and *Time for one value* tells which step waited for it.

![The runs and the steps of one flow over two weeks, with an afternoon when it failed](../images/playground/metrics-flow.webp)

For a flow with streams, it also tells how many items wait, and how far the streams are behind the clock.

![The streams of a flow that never stops, which fell behind for a while](../images/playground/metrics-streams.webp)

### Smoother or More Precise

Each point of a chart is an average, over a time that follows the period: 5 minutes when you look at an hour, and about 6 hours for two weeks. *Averaged over*, at the top, changes it. Longer is smoother, but hides what is short: to look at an incident, zoom in on it.

*Runs that go on*, *Places taken* and *Runs that wait for a place* aren't averaged: their spikes are what matters.

## With Your Own Prometheus and Grafana

The playground gives its metrics at `/q/metrics`, on the port 9190. [On Kubernetes](../kubernetes/README.md#watching-it), the Pulumi package can tell the Prometheus operator where that is. It doesn't deploy Prometheus or Grafana.

Import the two files of [`playground/services/grafana/dashboards`](/playground/services/grafana/dashboards) in your Grafana. In the settings of its Prometheus data source, *Scrape interval* has to be the one of your Prometheus: the package asks for 30 seconds by default.

> 🚨 Whoever can open the port 9190, Prometheus or Grafana sees the names of all the flows and of their steps, whatever their role in the playground. They never see values: metrics have none.
> Never open the port 9190 to the outside. The ingress of the Pulumi package doesn't.

## The Metrics

| Metric | What it tells | Labels |
|---|---|---|
| `playground_runs_running` | the runs in progress | `origin` |
| `playground_runs_waiting`, `playground_runs_limit` | the runs that wait for a place, and how many can run at once | `origin` |
| `playground_runs_ended_total` | the runs that ended | `origin`, `state` |
| `playground_run_wait_seconds` | how long runs waited for a place | `origin` |
| `playground_run_duration_seconds` | how long the runs took that succeeded or failed | `flow`, `origin` |
| `playground_flow_runs_ended_total` | the runs of a flow that ended | `flow`, `origin`, `state` |
| `playground_schedule_delay_seconds` | how late schedules started their runs. Up to a second is normal | |
| `playground_schedule_skipped_total` | the turns that were skipped because the flow was still running | |
| `playground_schedule_look_seconds` | how long the playground took to look for schedules that are due, which it does each second. `failed` means that the database didn't answer | `result` |
| `noleme_flow_*` | [the metrics of a flow](../11-micrometer.md) and of its steps | `flow`, `step`, `node`... |
| `http_server_requests_seconds` | the requests to the API | `method`, `uri`, `status` |
| `agroal_*`, `jvm_*` | the connections to the database, and Java | |

* `origin` is `manual`, `scheduled`, `always` (flows that never stop) or `call` (flows that are APIs).
* `state` is `succeeded`, `failed`, `stopped` or `lost`.
* `flow` is the name of the flow, not its title: it stays the same when you rename the flow. Flows that run before they are saved for the first time count together, as `(unsaved)`.
* `step` is the step as the flow names it, and `node` a part of it, when it has several.

A deleted flow keeps its metrics until the playground restarts, and Prometheus keeps what it has read as long as the rest.

## Good to Know

* **A restart puts the counters back to 0.** The rates of the dashboards cope with it. The figures *since the start* say what they are.
* **Lost runs** are those that a server left when it crashed or was killed: the next start counts them. A normal stop also loses the runs in progress, but too late for Prometheus to see it.
* **The first run of a flow after a restart** can be missing from the rates, if it's short.
* **A 95th percentile is an estimate**: it says that 95% of the runs took less than that, give or take the width of a bucket.
* **With thousands of flows**, the metrics of their steps can take too much room. Drop them in the configuration of Prometheus, under the job:
  ```yaml
  metric_relabel_configs: [{ source_labels: [__name__], regex: "noleme_flow_.*", action: drop }]
  ```
