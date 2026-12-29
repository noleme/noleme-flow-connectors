package com.noleme.flow.connect.agent.model;

import com.noleme.flow.connect.agent.model.AgentEvent.Call;
import com.noleme.flow.connect.agent.model.AgentEvent.Called;
import com.noleme.flow.connect.agent.model.AgentEvent.Text;
import com.noleme.flow.connect.agent.tool.AgentTool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Redirect;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A model of OpenAI, or of any server with an API in the same format ({@code /chat/completions}): Mistral, Ollama, vLLM…
 */
public final class OpenAiModel implements AgentModel
{
    private final HttpClient client;
    private final OpenAiProperties properties;
    private final Optional<String> key;
    private final String model;

    private static final TypeReference<Map<String, Object>> INPUT = new TypeReference<>() {};
    private static final JsonMapper JSON = new JsonMapper();
    private static final Logger logger = LoggerFactory.getLogger(OpenAiModel.class);

    /**
     * @param key a server of your own can go without one
     * @param model its id, as the server names it
     */
    public OpenAiModel(OpenAiProperties properties, Optional<String> key, String model)
    {
        if (model.isBlank())
            throw new IllegalArgumentException("the model needs a name");
        this.client = HttpClient.newBuilder().connectTimeout(properties.timeout()).followRedirects(Redirect.NEVER).build();
        this.properties = properties;
        this.key = key;
        this.model = model;
    }

    @Override
    public String answer(AgentQuestion question) throws IOException, InterruptedException
    {
        return new Conversation(false).answer(question, _ -> {});
    }

    @Override
    public AgentConversation begin()
    {
        return new Conversation(true);
    }

    private ObjectNode requestOf(AgentQuestion question, List<AgentTool> tools)
    {
        var request = JSON.createObjectNode().put("model", this.model);
        request.put(this.properties.limit().name().toLowerCase(Locale.ROOT), question.properties().longestAnswer());
        question.properties().effort().ifPresent(effort -> request.put("reasoning_effort", effort.name().toLowerCase(Locale.ROOT)));
        question.schema().ifPresent(schema -> request.set("response_format", JSON.valueToTree(Map.of("type", "json_schema", "json_schema", Map.of("name", "answer", "strict", true, "schema", schema)))));
        if (!tools.isEmpty())
            request.set("tools", JSON.valueToTree(tools.stream()
                .map(tool -> Map.of("type", "function", "function", Map.of("name", tool.name(), "description", tool.description(), "parameters", tool.schema())))
                .toList()));
        return request;
    }

    /** @return what the model reads */
    private static String run(Map<String, AgentTool> tools, JsonNode call, Consumer<AgentEvent> listener) throws InterruptedException
    {
        var id = call.path("id").asString("");
        var name = call.at("/function/name").asString("");
        var input = call.at("/function/arguments").asString("");
        listener.accept(new Call(id, name, inputOf(input)));
        try {
            var tool = tools.get(name);
            if (tool == null)
                throw new IOException("there is no tool named " + name);
            var result = tool.run(input);
            listener.accept(new Called(id, false));
            return result;
        }
        catch (IOException e) {
            listener.accept(new Called(id, true));
            return "Error: " + e.getMessage();
        }
    }

    /** Nothing if it isn't an object: the tool tells the model. */
    private static Map<String, Object> inputOf(String written)
    {
        try {
            return written.isBlank() ? Map.of() : JSON.readValue(written, INPUT);
        }
        catch (JacksonException _) {
            return Map.of();
        }
    }

    private static void requireWhole(JsonNode answer, AgentQuestion question) throws IOException
    {
        var choice = answer.path("choices").path(0);
        var refusal = choice.path("message").path("refusal").asString("");
        if (!refusal.isEmpty())
            throw NoAnswer.declined(Optional.of(refusal));
        var reason = answer.at("/error/message").asString(choice.path("finish_reason").asString("nothing was returned"));
        switch (reason) {
            case "stop", "tool_calls" -> {}
            case "length" -> throw NoAnswer.tooLong(question.properties());
            case "content_filter" -> throw NoAnswer.declined(Optional.empty());
            default -> throw NoAnswer.stopped(reason);
        }
    }

    private JsonNode ask(ObjectNode body, Consumer<AgentEvent> listener) throws IOException, InterruptedException
    {
        var request = HttpRequest.newBuilder(URI.create(this.properties.base().toString().replaceFirst("/+$", "") + "/chat/completions"))
            .header("Content-Type", "application/json")
            .POST(BodyPublishers.ofString(body.toString()));
        this.key.ifPresent(key -> request.header("Authorization", "Bearer " + key));

        var answer = this.send(request.build(), listener);
        var pause = this.properties.pause();
        for (int attempt = 1; isBusy(answer) && attempt < this.properties.attempts(); attempt++)
        {
            var told = answer.headers().firstValue("Retry-After").filter(seconds -> seconds.matches("\\d{1,9}")).map(Long::parseLong).map(Duration::ofSeconds).orElse(pause);
            var wait = told.compareTo(this.properties.longestPause()) < 0 ? told : this.properties.longestPause();
            logger.info("{} is too busy ({}), and is asked again in {} ms", this.properties.base().getHost(), answer.statusCode(), wait.toMillis());
            Thread.sleep(wait);
            pause = pause.multipliedBy(2);
            answer = this.send(request.build(), listener);
        }
        if (answer.statusCode() / 100 != 2)
            throw new IOException(this.properties.base().getHost() + " refused the request (" + answer.statusCode() + "): " + this.excerpt(answer.body()));
        try {
            var turn = JSON.readTree(answer.body());
            var text = turn.at("/choices/0/message/content").asString("");
            /* Some servers give a turn at once, whatever they are asked */
            if (!OpenAiStream.isOne(answer.headers()) && !text.isEmpty())
                listener.accept(new Text(text));
            return turn;
        }
        catch (JacksonException e) {
            throw new IOException(this.properties.base() + " doesn't answer in JSON. Check the address: " + this.excerpt(answer.body()), e);
        }
    }

    private static boolean isBusy(HttpResponse<String> answer)
    {
        return answer.statusCode() == 429 || answer.statusCode() >= 500;
    }

    /** The time limit is for the whole answer: that of a request can be for its start only. */
    private HttpResponse<String> send(HttpRequest request, Consumer<AgentEvent> listener) throws IOException, InterruptedException
    {
        var host = this.properties.base().getHost();
        var answer = this.client.sendAsync(request, OpenAiStream.orWhole(listener));
        try {
            return answer.get(this.properties.timeout().toMillis(), TimeUnit.MILLISECONDS);
        }
        catch (TimeoutException _) {
            throw new HttpTimeoutException(host + " takes more than " + this.properties.timeout().toMillis() / 1000. + " s to answer");
        }
        catch (ExecutionException e) {
            throw new IOException(host + " can't be reached: " + e.getCause(), e.getCause());
        }
        finally {
            answer.cancel(true);
        }
    }

    private String excerpt(String body)
    {
        var text = body.strip();
        return text.length() > this.properties.longestReason() ? text.substring(0, this.properties.longestReason()) + "…" : text;
    }

    @Override
    public void close()
    {
        this.client.shutdownNow();
    }

    private final class Conversation implements AgentConversation
    {
        /* When no one follows the answer, it comes at once: some servers don't tell how many tokens the others take */
        private final boolean isFollowed;
        /** With the calls, and what they returned, but without the instructions. */
        private List<JsonNode> said = List.of();

        private Conversation(boolean isFollowed)
        {
            this.isFollowed = isFollowed;
        }

        @Override
        public String answer(AgentQuestion question, Consumer<AgentEvent> listener) throws IOException, InterruptedException
        {
            var all = question.allTools();
            var tools = all.stream().collect(Collectors.toMap(AgentTool::name, Function.identity()));
            var request = OpenAiModel.this.requestOf(question, all);
            if (this.isFollowed)
                request.put("stream", true);
            var messages = request.putArray("messages");
            question.instructions().ifPresent(text -> messages.addObject().put("role", "system").put("content", text));
            messages.addAll(this.said);
            messages.addObject().put("role", "user").put("content", question.message());

            long read = 0;
            long written = 0;
            for (int turn = 1; turn <= question.properties().turns(); turn++)
            {
                var answer = OpenAiModel.this.ask(request, listener);
                read += answer.at("/usage/prompt_tokens").asLong(0);
                written += answer.at("/usage/completion_tokens").asLong(0);
                requireWhole(answer, question);
                var message = answer.at("/choices/0/message");
                messages.add(message);
                if (message.path("tool_calls").isEmpty())
                {
                    logger.info("{} answered in {} turn(s): {} tokens read, {} written", answer.path("model").asString(OpenAiModel.this.model), turn, read, written);
                    this.said = messages.valueStream().skip(question.instructions().isPresent() ? 1 : 0).toList();
                    return message.path("content").asString("");
                }
                /* What the last turn asks for would be done for nothing */
                if (turn == question.properties().turns())
                    break;
                for (var call : message.path("tool_calls"))
                    messages.addObject().put("role", "tool").put("tool_call_id", call.path("id").asString("")).put("content", run(tools, call, listener));
            }
            throw NoAnswer.tooManyTurns(question.properties());
        }
    }
}
