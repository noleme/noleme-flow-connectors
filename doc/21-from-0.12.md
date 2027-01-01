# Migrating from 0.12

It requires `noleme-flow` 0.21+.

| 0.12 | |
|---|---|
| `new FlowDefinition.Step(type, …, inside)` | has one more parameter, `onError`. `Map.of()` is for none |

Flow files work as they are. They can now [send what a step fails on to other steps](13-flow-files.md#when-a-step-fails).

In the playground:

* Stopping a run that never ends, such as one that reads a topic, completes what it took. It's then *Succeeded* rather than *Stopped*. Click *Stop now* to cut it.
* When the schedule of an always active flow changes, its run has 30 seconds to complete what it took. The setting is `playground.scheduler.end-timeout`.
