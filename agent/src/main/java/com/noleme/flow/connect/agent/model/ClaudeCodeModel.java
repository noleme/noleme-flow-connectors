package com.noleme.flow.connect.agent.model;

import com.noleme.flow.connect.agent.model.AgentEvent.Call;
import com.noleme.flow.connect.agent.model.AgentEvent.Called;
import com.noleme.flow.connect.agent.model.AgentEvent.Text;
import com.noleme.flow.connect.agent.tool.AgentServer;
import com.noleme.flow.connect.agent.tool.AgentTool;
import com.noleme.flow.connect.agent.tool.ServerTools;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The {@code claude} command of this machine, with the login that it has: a process for each answer. It has no file, no command and no
 * setting of who runs it, only the tools of the MCP servers of a question, and the web if it's asked for. It keeps a copy of the
 * conversations among those of who runs it, and none of a single answer.
 */
public final class ClaudeCodeModel implements AgentModel
{
    private final ClaudeCodeProperties properties;
    private final Optional<String> model;
    private final boolean isWithWeb;
    /** That of the conversations. The command finds one by the folder that it started from. */
    private Optional<Path> folder = Optional.empty();

    /* Without any, it takes itself for the assistant of a developer */
    private static final String INSTRUCTIONS = "You work on the value that you are given. Answer with the result alone.";
    private static final List<String> WEB = List.of("WebSearch", "WebFetch");
    private static final TypeReference<Map<String, Object>> INPUT = new TypeReference<>() {};
    private static final JsonMapper JSON = new JsonMapper();
    private static final Logger logger = LoggerFactory.getLogger(ClaudeCodeModel.class);

    /**
     * @param model such as {@code opus}. Without one, the command chooses
     */
    public ClaudeCodeModel(ClaudeCodeProperties properties, Optional<String> model)
    {
        this(properties, model.filter(name -> !name.isBlank()), false);
    }

    private ClaudeCodeModel(ClaudeCodeProperties properties, Optional<String> model, boolean isWithWeb)
    {
        this.properties = properties;
        this.model = model;
        this.isWithWeb = isWithWeb;
    }

    /** The same, which can also search the web and read its pages. */
    public ClaudeCodeModel withWeb()
    {
        return new ClaudeCodeModel(this.properties, this.model, true);
    }

    @Override
    public String answer(AgentQuestion question) throws IOException, InterruptedException
    {
        var folder = Files.createTempDirectory("agent");
        try {
            return new Conversation(false, () -> folder).answer(question, _ -> {});
        }
        finally {
            delete(folder);
        }
    }

    @Override
    public AgentConversation begin()
    {
        return new Conversation(true, this::folder);
    }

    private synchronized Path folder() throws IOException
    {
        if (this.folder.isEmpty())
            this.folder = Optional.of(Files.createTempDirectory("agent"));
        return this.folder.get();
    }

    private static void delete(Path folder) throws IOException
    {
        try (var all = Files.walk(folder)) {
            for (var one : all.toList().reversed())
                Files.delete(one);
        }
    }

    private static String serversOf(List<ServerTools> servers)
    {
        return JSON.writeValueAsString(Map.of("mcpServers", servers.stream().map(ServerTools::server).collect(Collectors.toMap(AgentServer::name, server -> Map.of(
            "type", "http",
            "url", server.address().toString(),
            "headers", server.headers(),
            "timeout", server.timeout().toMillis()
        )))));
    }

    private List<String> argumentsOf(AgentQuestion question, Path servers)
    {
        var web = this.isWithWeb ? WEB : List.<String>of();
        var allowed = Stream.concat(web.stream(), question.servers().stream().map(ServerTools::server).flatMap(server -> allowedOf(server).stream())).toList();
        var arguments = new ArrayList<>(List.of(
            this.properties.command(), "--print",
            "--system-prompt", question.instructions().orElse(INSTRUCTIONS),
            "--max-turns", "" + question.properties().turns(),
            /* Nor any file, command, setting, plugin or server of who runs this */
            "--restricted", "--tools", String.join(",", web), "--disable-slash-commands",
            "--strict-mcp-config", "--mcp-config", servers.toString(),
            "--permission-mode", "dontAsk", "--permission-prompts", "none"
        ));
        this.model.ifPresent(name -> arguments.addAll(List.of("--model", name)));
        question.properties().effort().ifPresent(effort -> arguments.addAll(List.of("--effort", effort.name().toLowerCase(Locale.ROOT))));
        question.schema().ifPresent(schema -> arguments.addAll(List.of("--json-schema", JSON.writeValueAsString(schema))));
        if (!allowed.isEmpty())
            arguments.addAll(List.of("--allowedTools", String.join(",", allowed)));
        return arguments;
    }

    /** The tools of a server that it can call, as it names them. */
    private static List<String> allowedOf(AgentServer server)
    {
        return server.tools().orElse(List.of("*")).stream().map(tool -> "mcp__" + server.name() + "__" + tool.replaceAll("[^a-zA-Z0-9_*-]", "_")).toList();
    }

    /** @return the last thing that it writes, which has the answer */
    private JsonNode run(List<String> arguments, AgentQuestion question, Path folder, Consumer<JsonNode> listener) throws IOException, InterruptedException
    {
        var process = this.start(arguments, question, folder);
        /* It stops if no one reads what it writes */
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var output = threads.submit(() -> this.read(process.inputReader(StandardCharsets.UTF_8), listener));
            var trouble = threads.submit(() -> new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8));
            threads.submit(() -> {
                try (var in = process.outputWriter(StandardCharsets.UTF_8)) {
                    in.write(question.message());
                }
                return null;
            });
            try {
                if (!process.waitFor(this.properties.timeout().toMillis(), TimeUnit.MILLISECONDS))
                    throw new IOException("Claude Code takes more than " + this.properties.timeout().toMillis() / 1000. + " s to answer");
                return switch (output.get()) {
                    case Output(var result, _) when result.isPresent() -> result.get();
                    /* It tells why in words */
                    case Output(_, var words) -> throw new IOException("Claude Code failed: " + this.excerpt(trouble.get().isBlank() ? words : trouble.get()));
                };
            }
            finally {
                /* The threads end with it, and with those that it started */
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
        }
        catch (ExecutionException e) {
            throw new IOException("What Claude Code writes can't be read: " + e.getCause().getMessage(), e.getCause());
        }
    }

    /** @param words what isn't an event */
    private record Output(Optional<JsonNode> result, String words) {}

    /** Each line is an event. Without a listener, there is only the last one. */
    private Output read(BufferedReader from, Consumer<JsonNode> listener) throws IOException
    {
        Optional<JsonNode> result = Optional.empty();
        var words = new StringBuilder();
        for (var line = from.readLine(); line != null; line = from.readLine())
            try {
                var event = JSON.readTree(line);
                listener.accept(event);
                if (event.path("type").asString("").equals("result"))
                    result = Optional.of(event);
            }
            catch (JacksonException _) {
                words.append(line).append('\n');
            }
        return new Output(result, words.toString());
    }

    private String excerpt(String words)
    {
        var text = words.strip();
        return text.length() > this.properties.longestReason() ? text.substring(0, this.properties.longestReason()) + "…" : text;
    }

    private Process start(List<String> arguments, AgentQuestion question, Path folder) throws IOException
    {
        /* From an empty folder: what is in the one that it starts from is a part of what it knows */
        var process = new ProcessBuilder(arguments).directory(folder.toFile());
        /* It would take a key over the login, and bill its owner */
        process.environment().keySet().removeAll(List.of("ANTHROPIC_API_KEY", "ANTHROPIC_AUTH_TOKEN"));
        process.environment().put("CLAUDE_CODE_MAX_OUTPUT_TOKENS", "" + question.properties().longestAnswer());
        try {
            return process.start();
        }
        catch (IOException e) {
            throw new IOException("Claude Code can't be started. The command " + this.properties.command() + " has to be installed on the server, and on its path", e);
        }
    }

    private static String answerOf(JsonNode said, AgentQuestion question) throws IOException
    {
        var usage = said.path("usage");
        logger.info("Claude Code answered in {} turn(s): {} tokens read, {} written",
            said.path("num_turns").asInt(0),
            usage.path("input_tokens").asLong(0) + usage.path("cache_read_input_tokens").asLong(0) + usage.path("cache_creation_input_tokens").asLong(0),
            usage.path("output_tokens").asLong(0)
        );
        var result = said.path("result").asString("");
        if (said.path("stop_reason").asString("").equals("refusal"))
            throw NoAnswer.declined(Optional.of(result));
        switch (said.path("subtype").asString("")) {
            case "success" -> {}
            case "error_max_turns" -> throw NoAnswer.tooManyTurns(question.properties());
            case "error_max_structured_output_retries" -> throw NoAnswer.withoutItsFields();
            default -> throw NoAnswer.stopped(said.path("errors").valueStream().map(JsonNode::asString).collect(Collectors.joining(". ")));
        }
        /* It calls it a success when its API refuses the request */
        if (said.path("is_error").asBoolean(false))
            throw new IOException("Claude Code couldn't answer: " + result);
        if (question.schema().isEmpty())
            return result;
        if (!said.has("structured_output"))
            throw NoAnswer.withoutItsFields();
        return said.get("structured_output").toString();
    }

    /** Each answer ends its process: only the folder is left. */
    @Override
    public synchronized void close()
    {
        try {
            if (this.folder.isPresent())
                delete(this.folder.get());
            this.folder = Optional.empty();
        }
        catch (IOException e) {
            logger.warn("The folder of the conversations is left", e);
        }
    }

    @FunctionalInterface
    private interface Folder
    {
        Path find() throws IOException;
    }

    private final class Conversation implements AgentConversation
    {
        private final boolean isFollowed;
        private final Folder folder;
        /** What the command calls it, once it answered. The thread that reads the answer sets it. */
        private volatile Optional<String> session = Optional.empty();

        /** @param isFollowed false for a single answer: the command only tells the result, and keeps nothing */
        private Conversation(boolean isFollowed, Folder folder)
        {
            this.isFollowed = isFollowed;
            this.folder = folder;
        }

        /**
         * @throws IllegalArgumentException if the question has tools of the application: a process can't call them
         */
        @Override
        public String answer(AgentQuestion question, Consumer<AgentEvent> listener) throws IOException, InterruptedException
        {
            if (!question.tools().isEmpty())
                throw new IllegalArgumentException("Claude Code only calls the tools of MCP servers, and can't use " + question.tools().stream().map(AgentTool::name).collect(Collectors.joining(", ")));
            /* When a server doesn't answer, the command does without it, and doesn't tell */
            for (var server : question.servers())
                server.all();

            /* Not among the arguments: others of this machine can read those, and it has the tokens */
            var servers = Files.createTempFile("agent", ".json");
            try {
                Files.writeString(servers, serversOf(question.servers()));
                var arguments = ClaudeCodeModel.this.argumentsOf(question, servers);
                arguments.addAll(this.isFollowed
                    ? List.of("--output-format", "stream-json", "--include-partial-messages", "--verbose")
                    : List.of("--output-format", "json", "--no-session-persistence"));
                this.session.ifPresent(session -> arguments.addAll(List.of("--resume", session)));
                return answerOf(ClaudeCodeModel.this.run(arguments, question, this.folder.find(), event -> this.tell(event, listener)), question);
            }
            finally {
                Files.delete(servers);
            }
        }

        private void tell(JsonNode event, Consumer<AgentEvent> listener)
        {
            switch (event.path("type").asString("")) {
                case "system" -> {
                    if (event.path("subtype").asString("").equals("init"))
                        this.session = Optional.of(event.path("session_id").asString());
                }
                case "stream_event" -> {
                    var delta = event.at("/event/delta");
                    if (delta.path("type").asString("").equals("text_delta"))
                        listener.accept(new Text(delta.path("text").asString("")));
                }
                case "assistant" -> {
                    for (var part : event.at("/message/content"))
                        if (part.path("type").asString("").equals("tool_use"))
                            listener.accept(new Call(part.path("id").asString(""), nameOf(part.path("name").asString("")), JSON.convertValue(part.path("input"), INPUT)));
                }
                case "user" -> {
                    for (var part : event.at("/message/content"))
                        if (part.path("type").asString("").equals("tool_result"))
                            listener.accept(new Called(part.path("tool_use_id").asString(""), part.path("is_error").asBoolean(false)));
                }
                default -> {}
            }
        }

        /** As the other models are told: {@code mcp__tickets__search} is {@code tickets_search}. */
        private static String nameOf(String tool)
        {
            return tool.replaceFirst("^mcp__(.+?)__", "$1_");
        }
    }
}
