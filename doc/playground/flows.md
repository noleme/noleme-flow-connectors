# Building & Running Flows

This page explains how to build a flow in [the playground](../14-playground.md), run it and find it again later. For what to write in its steps, see [Steps & Settings](../15-playground-steps.md).

## Blueprints

The home page has nine ready-made flows for common data tasks.

![The first blueprints](../images/playground/blueprints.webp)

Choose *Use it* to open a copy in the current workspace. You name it when you save it.
The databases, tables, files and APIs of a blueprint are only samples, listed at the top of its YAML: put your own in their place. Most blueprints also run as they are in the workspace *Demo*, on the data of [the demo shop](demo.md).
If you leave without changing anything, the copy is discarded.

You can also start from *New flow*, in *Flows*: from a small example, or by importing YAML or JSON.

## Editing a Flow

A flow is a YAML file, and the graph is another view of it. You can edit both, and they share the same undo history.
Editing the graph keeps the comments of the file.

![A search for a step to add, with the panels of the page collapsed](../images/playground/add-step.webp)

* **Add a step:** right-click the canvas, or drag a link to an empty spot. Steps are grouped by module, and you can search for them.
* **Link steps:** drag from the right side of a step to the left side of the next one. You can only link steps whose types match.
* **Configure a step:** select it. Mistakes are shown next to the setting they are about, and listed in *Debug*.
* **Select several steps:** drag a box around them, or hold Cmd or Ctrl and click each one. You can move, copy, cut and paste them, also between flows.
* **Wrap a step:** right-click it to add a retry, a time limit or a circuit breaker, to let the run continue when it fails, or to send what it fails on to other steps.

The color and the pictogram of a step show what it does with its values, such as starting a stream or joining two of them.

To leave more room for the graph, collapse the panels on the right and at the bottom with their arrows. Double-click a step to open it in the right panel again. A green dot on a tab means that there is something new in it.

*Save* creates a new version. The *Versions* tab compares any two of them, and restores an older one.

![What changed since an older version of a flow](../images/playground/versions.webp)

*Share* gives you the flow as YAML, JSON or Java, to [use it somewhere else](sharing.md).

### Using a Flow in Another One

Every saved flow is also a step, named `flows.` followed by its name. Its inputs become the inputs of the step, and its results become the outputs.

![A flow that uses two others as steps, with one of them open](../images/playground/nested.webp)

Click the arrow of the step to see what's inside. There, you can change the settings of a step **for this use only**: the original flow isn't affected.
To edit the original instead, choose *Open flow*.

## Running a Flow

*Run* starts the flow as it is on your screen, even if you haven't saved it. While it runs, the graph shows how many values went through each step.

The bottom panel then has everything about the run:

| Tab | What it shows |
|---|---|
| *Results* | the values collected by `flow.collect` and sampled by `flow.sample`, as tables, charts or maps. Samples show the latest values, even while the flow runs |
| *Timeline* | when each step was working |
| *Log* | what the steps logged |
| *Metrics* | how much time each step took, for this run or over the last ones |
| *Runs* | the previous runs of the flow, with their inputs |

![The timeline of a run, below its graph](../images/playground/timeline.webp)

Runs continue when you close the page. You can stop one at any time, and *Stop all* stops every run of the flow.
A run that never ends, such as one that reads a Kafka topic, completes what it already took, and succeeds. If that takes too long, *Stop now* cuts it. Any other run is cut at once.
A run is stopped after an hour, unless you [change this limit](configuration.md).

A step that starts a stream has two buttons of its own while it runs: *Pause*, and *End*, which completes the run with the values received so far.
This is how you get the totals of a flow that never ends by itself, such as `wikipedia-live-edits`.

> 💡 Neither *End* nor *Stop* outputs the last period of a `flow.per-period` if it isn't over. If your flow writes a file per period from a Kafka topic, the next run reads that period again, and its file is complete.

> 💡 The results keep the first 200 items of a list, and up to 1 MB per value. The log keeps the first 5,000 lines. The flow itself has no such limits.

### Inputs

Steps such as `flow.input-date` or `flow.input-number` ask for a value when the run starts. The cog next to *Run* opens a form with all of them.

![The run settings, with the inputs and the schedule of a flow](../images/playground/run-settings.webp)

Any setting of any step can use an input, as `${day}`. See [how to use inputs in settings](../15-playground-steps.md#using-inputs-in-settings).
Some values need no input, such as `${now.date}` for the date of the run or `${flow.name}` for the name of the flow: see [the variables](../15-playground-steps.md#variables).

In the same window, you can also have the flow run by itself: see [Schedules & APIs](schedules-and-apis.md).

## Following Your Flows

*Flows* lists the flows of the workspace, with their last run. The *Triggers* column shows what else can start each of them: its schedule, programs that call its API, or both. Hover over a trigger to see the details.
You can search flows by name, and filter them by trigger, for example to find those that are paused.
The last saved flows come first. Click on *Flow*, *Saved* or *Last run* to sort the list by it, and click again to reverse the order.

![The flows of a workspace, with what runs each of them](../images/playground/flows.webp)

*Runs* has the history of the whole workspace. You can filter it by flow, state, start time and duration, for example to find the runs that failed today.
The latest runs come first. Click on *Flow* or *Started* to sort them another way.

The number of runs at the same time is limited: 32 for those that people start, and 16 for those that schedules start. The others wait for their turn. An [admin of the playground](team.md#who-can-do-what) can change both limits for all workspaces, under *Run limits*, which nobody else sees. New limits apply immediately, and are kept after a restart.

![The history of a workspace](../images/playground/runs.webp)

Filters and sorting are kept in the address of the page, so you can bookmark them.
