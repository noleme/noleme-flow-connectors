# The Assistant

The speech bubble in the header opens a chat, next to any page. The assistant sees which flow you are looking at, and can write, check and run flows for you.
It can schedule them too: ask it to run a flow every morning at 8, to pause its schedule, or which flows run by themselves. It can also make a flow an API.
It can also set up the connections of a workspace, search the web, and look at a file or an API before writing the flow that reads it.
For a password, it only writes the name of a secret, and tells you which one to set. Never give it the password itself.

![The assistant explaining a flow](../images/playground/assistant.webp)

It asks for your permission before it changes or runs anything. It only sees the last saved version of a flow.

If you reload the page or leave it by mistake, the assistant keeps working: come back in the same tab, and the chat is there with the rest of the answer. Only *Stop* and *New chat* stop it.
The playground keeps chats in memory only, each for a day after its last use. They are lost when it is restarted, or when you close the tab.
With [the login](team.md), a chat is only for the person who opened it: not even an admin can open it.

> 🚨 The assistant doesn't ask before it reads something. It can read all your flows and their results, and open any web page.
> A malicious page could try to trick it into sending one to the other, so keep sensitive data out of your results.

## Choosing the Model

The assistant isn't tied to one provider. It can use any model that [agents](../19-agent.md) can use:

| Provider | `provider` | What it needs |
|---|---|---|
| OpenAI | `OPENAI` | an API key |
| Anthropic | `ANTHROPIC` | an API key |
| Mistral, Ollama, vLLM, or any server whose API has the format of OpenAI | `COMPATIBLE` | its address, and an API key if it asks for one |
| Claude Code | `CLAUDE_CODE` | the `claude` command on the server, signed in to an account |

Two models are ready to use, and `PLAYGROUND_CHAT_MODEL` chooses one:

* `claude-code`, the default, uses the `claude` command of the server.
* `anthropic` uses the API of Anthropic, with the key in `ANTHROPIC_API_KEY`. It's the default in Docker and on Kubernetes, where there is no `claude` command.

For any other, describe it in `config/application.yaml`, under a name of your choice, with [the same settings](../19-agent.md#in-a-file) as the `model` of an `agent` connection. Then choose it with `model`:

```yaml
playground:
  chat:
    model: openai
    models:
      openai:
        provider: OPENAI
        name: the-id-of-the-model
        key: { secret: OPENAI_API_KEY }
      mistral:
        provider: COMPATIBLE
        base: https://api.mistral.ai/v1
        name: mistral-large-latest
        key: { secret: MISTRAL_API_KEY }
      ollama:
        provider: COMPATIBLE
        base: http://localhost:11434/v1
        name: qwen3
```

`key` gives the name of a secret, not the key itself. Any name does: put the key in an environment variable with that name, or in a file with that name in the folder `secrets`. Flows can use the secrets of that folder, but not the variable.

* The model has to be able to call tools. A small one often picks the wrong tool, or writes flows that don't work.
* Only `ANTHROPIC` and `CLAUDE_CODE` can search the web, with `web: true`. With the others, the assistant can still look at an address that you give it.
* Some servers refuse an answer as long as `playground.chat.max-tokens` allows. Lower it if yours does.
* For faster answers, choose a smaller model, or set `playground.chat.effort` to `low`.

The `claude` command keeps its own copy of each chat, in `~/.claude/projects` of the account that runs the playground. Whoever can read that folder can read the chats of everyone, so choose another model for the playground of a team.

## Using Your Own Agent

The playground is also an MCP server, with the same tools. For example, with Claude Code:

```
claude mcp add --transport http flow-playground http://127.0.0.1:8190/mcp
```

An agent can do what the pages do, except delete flows, runs and workspaces. What it saves is a new version, so you can always go back.
It's then up to your agent to ask before it runs something.

If the playground has [a login](team.md), your agent signs in too, and can do what you can.
The provider needs a client for agents, without a secret, whose tokens have the client of the playground as their audience. The Keycloak of `compose.yaml` has one, named `agents`:

```
claude mcp add --transport http --client-id agents --callback-port 8765 flow-playground http://localhost:8190/mcp
```

Then choose the playground in `/mcp`, in Claude Code, to sign in.

An agent that can't sign in can use [an API key](team.md#api-keys) instead:

```
claude mcp add --transport http flow-playground https://flows.example.com/mcp --header "X-API-Key: $KEY"
```
