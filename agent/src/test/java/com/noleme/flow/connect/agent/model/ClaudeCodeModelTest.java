package com.noleme.flow.connect.agent.model;

import com.noleme.flow.connect.agent.AgentField;
import com.noleme.flow.connect.agent.AgentField.Type;
import com.noleme.flow.connect.agent.AgentProperties;
import com.noleme.flow.connect.agent.AgentProperties.Effort;
import com.noleme.flow.connect.agent.tool.AgentServer;
import com.noleme.flow.connect.agent.tool.AgentTool;
import com.noleme.flow.connect.agent.tool.FakeTickets;
import com.noleme.flow.connect.agent.tool.ServerTools;
import com.noleme.flow.connect.support.FakeWeb;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The command is a script that keeps what it is given, and answers as the real one was seen to do. */
class ClaudeCodeModelTest
{
    @TempDir
    private Path dir;
    private Path command;

    private static final AgentQuestion QUESTION = asking(AgentProperties.DEFAULT, List.of());

    @BeforeEach
    void start() throws Exception
    {
        this.command = this.dir.resolve("claude");
        Files.writeString(this.command, """
            #!/bin/sh
            cd=$(pwd); here=$(dirname "$0")
            for one in "$@"; do echo "$one"; [ -f "$one" ] && cp "$one" "$here/servers"; done > "$here/arguments"
            cat > "$here/question"
            echo "$CLAUDE_CODE_MAX_OUTPUT_TOKENS $cd" > "$here/environment"
            . "$here/answer"
            """);
        assertTrue(this.command.toFile().setExecutable(true));
    }

    @Test
    void tellsTheCommandWhatToDo() throws Exception
    {
        this.says("{\"subtype\":\"success\",\"is_error\":false,\"num_turns\":1,\"result\":\"It rains\",\"stop_reason\":\"end_turn\",\"usage\":{\"input_tokens\":11,\"output_tokens\":7}}");
        assertEquals("It rains", this.model(Duration.ofSeconds(10), "opus").answer(asking(new AgentProperties(Optional.of(Effort.LOW), 500, 3), List.of())));
        assertEquals("Sum it up", this.given("question"));
        var arguments = this.given("arguments");
        for (var part : List.of("--print\n--output-format\njson\n", "--system-prompt\nBe brief\n", "--max-turns\n3\n", "--model\nopus\n", "--effort\nlow\n", "--restricted\n--tools\n\n", "--strict-mcp-config\n--mcp-config\n"))
            assertTrue(arguments.contains(part), arguments);
        assertFalse(arguments.contains("--allowedTools") || arguments.contains("--json-schema"), arguments);

        var environment = this.given("environment").strip().split(" ", 2);
        assertEquals("500", environment[0]);
        assertFalse(Files.exists(Path.of(environment[1])), "its folder is left");
    }

    @Test
    void answersInJson() throws Exception
    {
        var question = new AgentQuestion(Optional.empty(), "Read it", List.of(), List.of(), Optional.of(AgentField.schemaOf(List.of(AgentField.of("city", Type.TEXT, "Where")))), AgentProperties.DEFAULT);
        this.says("{\"subtype\":\"success\",\"is_error\":false,\"result\":\"Here it is\",\"structured_output\":{\"city\":\"Brest\"}}");
        assertEquals("{\"city\":\"Brest\"}", this.model().answer(question));
        assertTrue(this.given("arguments").contains("--json-schema\n{\"type\":\"object\",\"properties\":{\"city\":"), this.given("arguments"));

        /* It says so when a text came in place of the fields */
        this.says("{\"subtype\":\"success\",\"is_error\":false,\"result\":\"I can't tell\"}");
        assertTrue(this.failure(question).startsWith("The answer doesn't have the fields that it was asked for"));
    }

    @Test
    void usesMcpServers() throws Exception
    {
        try (var web = new FakeWeb()) {
            FakeTickets.at(web, "/mcp");
            var server = new AgentServer("tickets", web.uri("/mcp"), Optional.of("t0ken"), Optional.of(List.of("search", "close.all")), Duration.ofSeconds(5));
            try (var tickets = new ServerTools(server)) {
                this.says("{\"subtype\":\"success\",\"is_error\":false,\"result\":\"Twice\"}");
                assertEquals("Twice", this.model().answer(asking(AgentProperties.DEFAULT, List.of(tickets))));
                assertEquals(
                    ModelTest.JSON.valueToTree(Map.of("mcpServers", Map.of("tickets", Map.of("type", "http", "url", server.address().toString(), "headers", Map.of("Authorization", "Bearer t0ken"), "timeout", 5000)))),
                    ModelTest.JSON.readTree(this.given("servers"))
                );
                assertTrue(this.given("arguments").contains("--allowedTools\nmcp__tickets__search,mcp__tickets__close_all\n"), this.given("arguments"));
                assertFalse(this.given("arguments").contains("t0ken"));

                /* The command itself would answer without it */
                web.close();
                assertTrue(this.failure(asking(AgentProperties.DEFAULT, List.of(tickets))).startsWith("The MCP server tickets doesn't give its tools"));
            }
        }
    }

    @Test
    void tellsWhyThereIsNoAnswer() throws Exception
    {
        this.says("{\"subtype\":\"success\",\"is_error\":true,\"stop_reason\":\"refusal\",\"result\":\"not this\"}");
        assertEquals("The model declined to answer: not this", this.failure(QUESTION));
        this.says("{\"subtype\":\"error_max_turns\",\"is_error\":true,\"errors\":[\"Reached maximum number of turns (10)\"]}");
        assertEquals("The agent still has no answer after 10 turns. Raise turns, or ask for less", this.failure(QUESTION));
        this.says("{\"subtype\":\"success\",\"is_error\":true,\"result\":\"Not logged in\"}");
        assertEquals("Claude Code couldn't answer: Not logged in", this.failure(QUESTION));
        this.says("{\"subtype\":\"error_during_execution\",\"is_error\":true,\"errors\":[\"It broke\"]}");
        assertEquals("The answer stopped before its end: It broke", this.failure(QUESTION));

        /* One that is too old */
        this.does("echo \"error: unknown option '--restricted'\" >&2; exit 1");
        assertEquals("Claude Code failed: error: unknown option '--restricted'", this.failure(QUESTION));

        var tool = new AgentTool("stock", "", Map.of("type", "object"), _ -> "");
        var question = new AgentQuestion(Optional.empty(), "Sum it up", List.of(tool), List.of(), Optional.empty(), AgentProperties.DEFAULT);
        assertEquals("Claude Code only calls the tools of MCP servers, and can't use stock", this.failure(question));
        this.command = this.dir.resolve("nothing");
        assertTrue(this.failure(QUESTION).startsWith("Claude Code can't be started. The command "));
    }

    @Test
    void stopsACommandThatNeverEnds() throws Exception
    {
        this.does("sleep 30");
        var hurried = this.model(Duration.ofMillis(300), "");
        var error = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> assertThrows(IOException.class, () -> hurried.answer(QUESTION)));
        assertEquals("Claude Code takes more than 0.3 s to answer", error.getMessage());

        /* As when the run is stopped */
        var isOver = new CountDownLatch(1);
        var waiting = Thread.ofVirtual().start(() -> {
            assertThrows(InterruptedException.class, () -> this.model().answer(QUESTION));
            isOver.countDown();
        });
        ModelTest.sleep(Duration.ofMillis(300));
        waiting.interrupt();
        assertTrue(isOver.await(10, TimeUnit.SECONDS));
    }

    private ClaudeCodeModel model()
    {
        return this.model(Duration.ofSeconds(20), "");
    }

    private ClaudeCodeModel model(Duration timeout, String name)
    {
        return new ClaudeCodeModel(new ClaudeCodeProperties(this.command.toString(), timeout, 500), Optional.of(name));
    }

    private void says(String json) throws IOException
    {
        this.does("cat <<'END'\n" + json + "\nEND");
    }

    private void does(String script) throws IOException
    {
        Files.writeString(this.dir.resolve("answer"), script + "\n");
    }

    private String given(String name) throws IOException
    {
        return Files.readString(this.dir.resolve(name));
    }

    private String failure(AgentQuestion question)
    {
        return assertThrows(Exception.class, () -> this.model().answer(question)).getMessage();
    }

    private static AgentQuestion asking(AgentProperties properties, List<ServerTools> servers)
    {
        return new AgentQuestion(Optional.of("Be brief"), "Sum it up", List.of(), servers, Optional.empty(), properties);
    }
}
