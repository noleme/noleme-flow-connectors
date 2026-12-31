# Schedules & APIs

A flow can run without anyone in [the playground](../14-playground.md): on a schedule, or when a program calls it. To set up either of them, click the cog next to *Run*.

## Schedules

A flow can run:

* **at intervals**, such as every 10 minutes
* **with a cron expression**, such as `0 2 * * *` for every day at 2:00, in the time zone you choose
* **always**, in which case it restarts each time it ends

A schedule has its own inputs. For example, use `${yesterday}` as the day of a flow that runs every night. These inputs can use `${today}`, `${yesterday}` and [the variables](../15-playground-steps.md#variables), such as `${now.time}`.

A few rules make schedules predictable:

* Scheduled runs use the **last saved version** of the flow. When you save an always active flow, it restarts with the new version. If the new version has problems, the previous one keeps running.
* **Runs never overlap.** If the flow is still running when its turn comes, that turn is skipped. The window shows how many turns were skipped.
* **Missed turns are caught up once.** If the playground was off, it makes a single run at the next start, for the last turn that was missed.
* An **always active** flow can't be started by hand. It waits 5 seconds before it restarts, and longer after each failure, up to 5 minutes. Stopping its run disables the schedule.

An always active flow can process data as it arrives. In the workspace *Demo*, `live-orders` follows [the orders of a website](demo.md#following-the-orders-live): it saves each one, and writes a file per minute.
To try it, set its schedule to *Always active*. The orders and the files appear on the page of the shop, <http://localhost:8190/demo/>.

## Calling a Flow from a Program

A flow can also be an API: a program sends it inputs over HTTP, and gets one of its results. Enable it in the same window, under *API*. There you choose:

* **the HTTP verb**: `POST` by default, or `GET`, `PUT`, `PATCH` or `DELETE`. The API only answers to that one
* **the answer**: one of the results that `flow.collect` keeps, as JSON or as plain text
* **the inputs that callers can send**: click *Add input* for each of them. You can give it a default value, for the requests that don't send it. The other inputs keep the flow's own default value

![A flow that programs can call, and that lets them send one of its two inputs](../images/playground/run-settings-api.webp)

A request then sends these inputs as a JSON object. The window has an example to copy, for [curl](https://curl.se) or [HTTPie](https://httpie.io/cli):

```
curl https://flows.example.com/api/flows/run/2ef6456c-1932-4149-9917-67ab6e8a214a \
  -H "Content-Type: application/json" \
  -d '{ "day": "2026-12-28", "customers": ["c1", "c2"] }'
```

With `GET` and `DELETE`, the inputs are in the address instead. Repeat an input to send a list:

```
curl 'https://flows.example.com/api/flows/run/2ef6456c-1932-4149-9917-67ab6e8a214a?day=2026-12-28&customers=c1&customers=c2'
```

* **Use `GET` only for flows that read.** Opening the address is enough to run the flow, and a link preview can do it too. A link or a page of another site gets a 403, as long as the playground is on HTTPS or on `localhost`: browsers don't tell where a request comes from otherwise.
* **Don't send secrets this way**: servers often write addresses in their logs. An address is also limited to about 4,000 characters.

The answer is the result itself, without anything around it. If the playground [has a login](team.md), add an [API key](team.md#api-keys): one that can only call APIs is enough.

* Calls run the **last saved version** of the flow. Each one is in its *Runs*, and the header `X-Run-Id` of the answer has the id of the run.
* A call waits for **30 seconds** at most, and the number of calls at the same time is limited. You can [change both](configuration.md).
* **A flow that never ends can't be an API**: one that is always active, or that waits for new records with `kafka.read`.
* The connections of the flow stay open between calls, for an hour after the last one.

### Caching the Answers

By default, each call runs the flow. If the flow is slow, or if its data doesn't change often, choose *Reuse answers* under *Cache*, and for how long: from 1 second to 1 day. During this time, calls with the same inputs get the same answer, and the flow doesn't run again.

* The answer has the header `Age`: how many seconds ago it was made. `X-Run-Id` is still the run that made it.
* When several identical calls arrive at the same time, the flow runs once for all of them.
* Failed runs are never cached. The cache is also emptied when you save the flow or its API.
* Don't use it for a flow that has to do something at each call, such as writing a row or sending a message.
* The cache is in the memory of the server, so it starts empty after a restart. If you run several servers, each has its own.

### Status Codes

| Answer | What it means |
|---|---|
| 200 | the result |
| 204 | the run ended without this result, for example because a condition stopped it |
| 400 | an input is missing, unknown or wrong. The message says which one |
| 404 | the flow has no API, it's disabled, or the key can't use it |
| 405 | the API has another verb. The header `Allow` says which one |
| 409 | the flow can't be called as it was last saved. Its page shows why |
| 502 | the run failed. The answer has its id, and its page shows why |
| 503 | too many calls run at once, or the server is stopping: try again |
| 504 | the run took too long, and was stopped |

> 💡 To receive a whole object from the caller, use `flow.input-json`.
