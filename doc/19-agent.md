# Agents

`noleme-flow-connect-agent` gives the values of a flow to an AI agent, with the model of your choice. An agent answers with a text, or with an item that has the fields you choose.

```xml
<dependency>
    <groupId>com.noleme</groupId>
    <artifactId>noleme-flow-connect-agent</artifactId>
    <version>0.10</version>
</dependency>
```

An `Agent` is a model, and the way to reach it. Any number of flows can share one. Close it when you no longer need it:

```java
static Agent atAnthropic()
{
    return new Agent(new AnthropicModel(AnthropicOkHttpClient.fromEnv(), "claude-opus-5-6"));
}

static Agent atOpenAi(String key, String model)
{
    return new Agent(new OpenAiModel(OpenAiProperties.DEFAULT, Optional.of(key), model));
}

static Agent onThisMachine(String model)
{
    var ollama = OpenAiProperties.compatible(URI.create("http://localhost:11434/v1"));
    return new Agent(new OpenAiModel(ollama, Optional.empty(), model));
}

static Agent withClaudeCode()
{
    return new Agent(new ClaudeCodeModel(ClaudeCodeProperties.DEFAULT, Optional.empty()));
}
```

| `AgentModel` | |
|---|---|
| `AnthropicModel` | the [Claude](https://platform.claude.com/docs) models, 4.6 and newer, with the [SDK of Anthropic](https://github.com/anthropics/anthropic-sdk-java) |
| `OpenAiModel` | the models of [OpenAI](https://platform.openai.com/docs), and any server whose API has the same format, such as Mistral, Ollama or vLLM |
| `ClaudeCodeModel` | the `claude` command of the server, with [its login](https://code.claude.com/docs/en/authentication) |
| your own | a class that answers a question, and begins conversations if you need some |

The rest of a flow is the same with any of them.

Each value is at least one request, which most providers bill. Try a flow on a few values first.

### Claude Code

`ClaudeCodeModel` starts the [`claude` command](https://code.claude.com/docs/en/headless) for each value, and needs no key: the command has to be installed and logged in on the server that runs the flow.

* It can't read files or run commands, and doesn't use the settings, the plugins or the servers of whoever is logged in. It only has the prompt, the value, the MCP servers that a task names, and the web if you ask for it.
* It can't call the functions of your application, since it runs in a process of its own: a task `withTools(...)` fails. Give them with an MCP server.
* Starting a process takes longer than sending a request: it's made for tens of values, not for thousands.

## Steps

| step | from → to | |
|---|---|---|
| `FlowAgent.ask(agent, task)` | `String → String` | gives what the agent answers about a text |
| `FlowAgent.extract(agent, task, fields)` | `String → Map<String, Object>` | finds fields in a text, and gives them as an item |

This flow reads the letters that a shop gets, four at a time:

```java
static Recipient<List<Map<String, Object>>> requests(Agent agent, List<String> letters)
{
    var task = AgentTask.of("This is a letter to a shop. Find what the customer asks for.");
    var fields = List.of(
        AgentField.of("customer", Type.TEXT, "The name of the customer"),
        AgentField.of("order", Type.INTEGER, "The number of the order that it is about"),
        AgentField.ofChoices("wants", "What the customer asks for", "refund", "exchange", "answer")
    );
    return Flow.from(() -> letters)
        .stream(IterableGenerator::new).setMaxParallelism(4)
        .pipe(FlowAgent.extract(agent, task, fields))
        .accumulate(List::copyOf)
        .collect()
    ;
}
```

* The types are `TEXT`, `INTEGER`, `NUMBER`, `BOOLEAN` and `DATE`. An answer without the fields, or with other types, fails.
* A field that isn't in the text is `null`.
* `whichIsAList()` gives every value of a field instead of a single one.
* A model can be wrong: check what matters.

## Tools

By default, an agent only has the prompt and the value. With tools, it goes on until it has an answer: it calls one, reads what it returns, then calls another or answers.

A tool is a function of your application. The model chooses when to call it, and what to give it:

```java
static Recipient<String> answer(Agent agent, String letter, Function<String, Integer> stock)
{
    var product = AgentField.of("product", Type.TEXT, "The name of the product, as in the catalogue");
    var left = AgentTool.of("stock", "Tells how many of a product are left in the warehouse", List.of(product), asked -> "" + stock.apply((String) asked.get("product")));
    var task = AgentTask.of("Answer this letter from a customer.")
        .withInstructions("You work for a shop that sells mugs. Be kind, and never promise a date.")
        .withTools(left);

    return Flow.from(() -> letter).pipe(FlowAgent.ask(agent, task)).collect();
}
```

Tools can also come from an [MCP](https://modelcontextprotocol.io) server. The `Agent` has the servers, and a task names those that it uses:

```java
static Agent withTickets(AnthropicModel model, String token)
{
    var tickets = new AgentServer("tickets", URI.create("https://tickets.example.org/mcp"), Map.of("Authorization", "Bearer " + token), Optional.of(List.of("search")), Duration.ofSeconds(30));
    return new Agent(model, tickets);
}
```

```java
static Recipient<String> known(Agent agent, String problem)
{
    var task = AgentTask.of("Has this happened before? Tell which tickets are about it.").withServers("tickets");

    return Flow.from(() -> problem).pipe(FlowAgent.ask(agent, task)).collect();
}
```

* Your application calls the servers, so they can be on a private network. The list of tools, here `search`, limits what the agent can use.
* When a tool fails, the model is told why, and can do something else.
* `AnthropicModel` can search the web by itself: `model.withWeb("example.org")`, or `withWeb()` for all of the web. So can `ClaudeCodeModel`, on all of the web. The other models need an MCP server that searches.

The text of a letter or of a web page can try to give orders to the agent. It is told not to follow them, but this isn't a guarantee: only give it tools that do no harm when they are misused.

## Conversations

A flow asks one question for each value, and each stands alone. To let people chat with a model in your own application, use the model without a flow:

```java
static void chat(AgentModel model, List<String> questions, Consumer<String> page) throws Exception
{
    var conversation = model.begin();
    for (var question : questions)
    {
        var asked = new AgentQuestion(Optional.of("You help the customers of a shop."), question, List.of(), List.of(), Optional.empty(), AgentProperties.DEFAULT);
        conversation.answer(asked, event -> {
            if (event instanceof AgentEvent.Text(var text))
                page.accept(text);
        });
    }
}
```

* `begin()` starts a conversation. Each question follows from those before it.
* `answer(question, listener)` gives the answer to `listener` as it arrives: some `Text`, then a `Call` of a tool, whether it worked with `Called`, and so on. It returns the whole answer once it's over.
* To stop an answer, interrupt its thread. A question that has no whole answer isn't remembered.
* A conversation is only in memory. That of `ClaudeCodeModel` is also kept by the command, in `~/.claude/projects`.

## Settings

`AgentProperties.DEFAULT` has the usual ones, and `task.withProperties(...)` takes others:

| `AgentProperties` | default | |
|---|---|---|
| `effort` | that of the model | how much the model thinks, from `LOW` to `MAX`. Some models don't take it, and their API refuses the request |
| `longestAnswer` | 16,000 | in tokens of about 4 characters, with what the model thinks before it answers |
| `turns` | 10 | how many times it can call its tools and read what they return, for one value |

`OpenAiProperties` sets the address of the API, and how long to wait for it:

| `OpenAiProperties` | default | |
|---|---|---|
| `base` | OpenAI's | what comes before `/chat/completions` |
| `limit` | `MAX_COMPLETION_TOKENS` | how the API calls the longest answer. `compatible(...)` uses the older name, `MAX_TOKENS` |
| `timeout` | 10 min | for each turn |
| `attempts` | 3 | how many times to ask when the API is too busy |
| `pause`, `longestPause` | 1 s, 1 min | how long to wait before asking again, if the API doesn't say. It doubles each time |
| `longestReason` | 500 | how many characters to show of the reason when a request is refused |

`ClaudeCodeProperties` has fewer settings, as the command handles retries by itself:

| `ClaudeCodeProperties` | default | |
|---|---|---|
| `command` | `claude` | its name if it's on the path, or where it is |
| `timeout` | 10 min | for a whole answer, with all of its turns |
| `longestReason` | 500 | how many characters to show of what it writes when it fails |

With `AnthropicModel`, set these on its client. For Claude, also note that:

* When the safeguards of a model decline a request, Anthropic can have another model answer it. The logs tell which one did.
* Claude Opus 5.6 needs an organization whose data is kept for 30 days. Without it, choose [another model](https://platform.claude.com/docs/en/models/overview).

The logs tell how many tokens each value took.

## In a File

The module of [flow files](13-flow-files.md) is `agent`, with the steps `agent.ask` and `agent.extract`. Its connection tells which model it is, and who serves it:

```yaml
connections:
  reader:
    type: agent
    config:
      model:
        provider: ANTHROPIC
        name: claude-opus-5-6
        key: { secret: ANTHROPIC_API_KEY }
steps:
  letter:  { type: flow.input-text, config: { key: letter } }
  request:
    type: agent.extract
    connection: reader
    in: letter
    config:
      prompt: This is a letter to a shop. Find what the customer asks for.
      fields:
        - { name: customer }
        - { name: wants, choices: [refund, exchange, answer] }
  result:  { type: flow.collect, in: request, config: { name: request } }
```

To use another model, only the connection changes:

```yaml
connections:
  reader:
    type: agent
    config:
      model:
        provider: COMPATIBLE
        base: http://localhost:11434/v1
        name: qwen3
```

Each provider has settings of its own:

| `provider` | needs | can have |
|---|---|---|
| `ANTHROPIC` | `name`, `key` | `web`, and `sites` to limit it. `base`, `timeout`, `attempts` |
| `OPENAI` | `name`, `key` | `base`, `timeout`, `attempts` |
| `COMPATIBLE` | `name`, `base` | `key`, `timeout`, `attempts` |
| `CLAUDE_CODE` | | `name`, such as `opus`. `web`, `timeout` |

A file can't choose the command that `CLAUDE_CODE` runs: it's always `claude`.

MCP servers are in the connection too, and a step names those that its agent can use:

```yaml
connections:
  helper:
    type: agent
    config:
      model: { provider: ANTHROPIC, name: claude-opus-5-6, key: { secret: ANTHROPIC_API_KEY } }
      servers:
        - { name: tickets, address: "https://tickets.example.org/mcp", token: { secret: TICKETS_TOKEN }, tools: [search] }

steps:
  problem: { type: flow.input-text, config: { key: problem } }
  known:   { type: agent.ask, in: problem, config: { prompt: Has this happened before? Tell which tickets are about it., servers: [tickets], effort: LOW } }
  result:  { type: flow.collect, in: known, config: { name: answer } }
```

[All the steps](16-all-steps.md#agent) has every setting. From Java, the connection is the record `AgentApi`, and the steps are `AgentAsk` and `AgentExtractItem`: see [Steps by Name](01-principles.md#steps-by-name).

## What Can Go Wrong

| | |
|---|---|
| the API is too busy | it is asked again, up to `attempts` times, then the run fails |
| the model declines to answer | the run fails, with the reason if there is one |
| the answer is longer than `longestAnswer` | the run fails: a part of an answer isn't given as if it were whole |
| there is no answer after `turns` | the run fails |
| the answer doesn't have the fields that were asked for | the run fails. Small models do it more often. Asking again can work: see [retries](12-resilience.md) |

`nonFatal()` leaves out the values that have no answer, instead of stopping the run.
