package com.noleme.flow.connect.agent.model;

import com.noleme.flow.connect.agent.tool.AgentServer;
import com.noleme.flow.connect.agent.tool.AgentTool;
import com.noleme.flow.connect.agent.tool.ServerTools;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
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
import java.util.stream.Collectors;

/**
 * The {@code claude} command of this machine, with the login that it has: a process for each answer. It has no file, no command and no
 * setting of who runs it, only the tools of the MCP servers of a question.
 */
public final class ClaudeCodeModel implements AgentModel
{
    private final ClaudeCodeProperties properties;
    private final Optional<String> model;

    /* Without any, it takes itself for the assistant of a developer */
    private static final String INSTRUCTIONS = "You work on the value that you are given. Answer with the result alone.";
    private static final JsonMapper JSON = new JsonMapper();
    private static final Logger logger = LoggerFactory.getLogger(ClaudeCodeModel.class);

    /**
     * @param model such as {@code opus}. Without one, the command chooses
     */
    public ClaudeCodeModel(ClaudeCodeProperties properties, Optional<String> model)
    {
        this.properties = properties;
        this.model = model.filter(name -> !name.isBlank());
    }

    /**
     * @throws IllegalArgumentException if the question has tools of the application: a process can't call them
     */
    @Override
    public String answer(AgentQuestion question) throws IOException, InterruptedException
    {
        if (!question.tools().isEmpty())
            throw new IllegalArgumentException("Claude Code only calls the tools of MCP servers, and can't use " + question.tools().stream().map(AgentTool::name).collect(Collectors.joining(", ")));
        /* When a server doesn't answer, the command does without it, and doesn't tell */
        for (var server : question.servers())
            server.all();

        var directory = Files.createTempDirectory("agent");
        try {
            /* Not among the arguments: others of this machine can read those, and it has the tokens */
            var servers = Files.writeString(directory.resolve("servers.json"), serversOf(question.servers()));
            return answerOf(this.run(this.argumentsOf(question, servers), question, directory), question);
        }
        finally {
            try (var all = Files.walk(directory)) {
                for (var one : all.toList().reversed())
                    Files.delete(one);
            }
        }
    }

    private static String serversOf(List<ServerTools> servers)
    {
        return JSON.writeValueAsString(Map.of("mcpServers", servers.stream().map(ServerTools::server).collect(Collectors.toMap(AgentServer::name, server -> Map.of(
            "type", "http",
            "url", server.address().toString(),
            "headers", server.token().map(token -> Map.of("Authorization", "Bearer " + token)).orElse(Map.of()),
            "timeout", server.timeout().toMillis()
        )))));
    }

    private List<String> argumentsOf(AgentQuestion question, Path servers)
    {
        var arguments = new ArrayList<>(List.of(
            this.properties.command(), "--print", "--output-format", "json", "--no-session-persistence",
            "--system-prompt", question.instructions().orElse(INSTRUCTIONS),
            "--max-turns", "" + question.properties().turns(),
            /* Nor any file, command, setting, plugin or server of who runs this */
            "--restricted", "--tools", "", "--disable-slash-commands",
            "--strict-mcp-config", "--mcp-config", servers.toString(),
            "--permission-mode", "dontAsk", "--permission-prompts", "none"
        ));
        this.model.ifPresent(name -> arguments.addAll(List.of("--model", name)));
        question.properties().effort().ifPresent(effort -> arguments.addAll(List.of("--effort", effort.name().toLowerCase(Locale.ROOT))));
        question.schema().ifPresent(schema -> arguments.addAll(List.of("--json-schema", JSON.writeValueAsString(schema))));
        if (!question.servers().isEmpty())
            arguments.addAll(List.of("--allowedTools", question.servers().stream().map(ServerTools::server).flatMap(server -> allowedOf(server).stream()).collect(Collectors.joining(","))));
        return arguments;
    }

    /** The tools of a server that it can call, as it names them. */
    private static List<String> allowedOf(AgentServer server)
    {
        return server.tools().orElse(List.of("*")).stream().map(tool -> "mcp__" + server.name() + "__" + tool.replaceAll("[^a-zA-Z0-9_*-]", "_")).toList();
    }

    private JsonNode run(List<String> arguments, AgentQuestion question, Path directory) throws IOException, InterruptedException
    {
        var process = this.start(arguments, question, directory);
        /* It stops if no one reads what it writes */
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var output = threads.submit(() -> textOf(process.getInputStream()));
            var trouble = threads.submit(() -> textOf(process.getErrorStream()));
            threads.submit(() -> {
                try (var in = process.outputWriter(StandardCharsets.UTF_8)) {
                    in.write(question.message());
                }
                return null;
            });
            try {
                if (!process.waitFor(this.properties.timeout().toMillis(), TimeUnit.MILLISECONDS))
                    throw new IOException("Claude Code takes more than " + this.properties.timeout().toMillis() / 1000. + " s to answer");
                return this.read(output.get(), trouble.get());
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

    private Process start(List<String> arguments, AgentQuestion question, Path directory) throws IOException
    {
        /* From an empty folder: what is in the one that it starts from is a part of what it knows */
        var process = new ProcessBuilder(arguments).directory(directory.toFile());
        /* It would take a key over the login, and bill its owner */
        process.environment().keySet().removeAll(List.of("ANTHROPIC_API_KEY", "ANTHROPIC_AUTH_TOKEN"));
        process.environment().put("CLAUDE_CODE_MAX_OUTPUT_TOKENS", "" + question.properties().longestAnswer());
        try {
            return process.start();
        }
        catch (IOException e) {
            throw new IOException("Claude Code can't be started. The command " + this.properties.command() + " has to be installed on this machine, and on its path", e);
        }
    }

    private static String textOf(InputStream stream) throws IOException
    {
        return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    }

    private JsonNode read(String output, String trouble) throws IOException
    {
        try {
            var said = JSON.readTree(output);
            if (said.has("subtype"))
                return said;
        }
        catch (JacksonException _) {
            /* It tells why in words */
        }
        var reason = (trouble.isBlank() ? output : trouble).strip();
        throw new IOException("Claude Code failed: " + (reason.length() > this.properties.longestReason() ? reason.substring(0, this.properties.longestReason()) + "…" : reason));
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

    /** There is nothing left: each answer ends its process. */
    @Override
    public void close() {}
}
