package com.noleme.flow.connect.agent.model;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.JsonValue;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.helpers.BetaMessageAccumulator;
import com.anthropic.helpers.BetaRunnableTool;
import com.anthropic.helpers.BetaToolRunner;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaCacheControlEphemeral;
import com.anthropic.models.beta.messages.BetaJsonOutputFormat;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaMessageParam;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaRawMessageStreamEvent;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.BetaTool;
import com.anthropic.models.beta.messages.BetaToolResultBlockParam;
import com.anthropic.models.beta.messages.BetaWebFetchTool20260318;
import com.anthropic.models.beta.messages.BetaWebSearchTool20260318;
import com.anthropic.models.beta.messages.MessageCreateParams;
import com.anthropic.models.beta.messages.ToolRunnerCreateParams;
import com.fasterxml.jackson.core.type.TypeReference;
import com.noleme.flow.connect.agent.AgentProperties;
import com.noleme.flow.connect.agent.model.AgentEvent.Call;
import com.noleme.flow.connect.agent.model.AgentEvent.Called;
import com.noleme.flow.connect.agent.model.AgentEvent.Text;
import com.noleme.flow.connect.agent.tool.AgentTool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * A Claude model, 4.6 or newer, at Anthropic.
 */
public final class AnthropicModel implements AgentModel
{
    private final AnthropicClient client;
    private final String model;
    private final Optional<List<String>> web;

    private static final TypeReference<Map<String, Object>> INPUT = new TypeReference<>() {};
    private static final Logger logger = LoggerFactory.getLogger(AnthropicModel.class);

    /**
     * @param client such as {@code AnthropicOkHttpClient.fromEnv()}. It is closed with the model
     * @param model its id, such as {@code claude-opus-5-6}
     */
    public AnthropicModel(AnthropicClient client, String model)
    {
        this(client, model, Optional.empty());
    }

    private AnthropicModel(AnthropicClient client, String model, Optional<List<String>> web)
    {
        if (model.isBlank())
            throw new IllegalArgumentException("the model needs a name");
        this.client = client;
        this.model = model;
        this.web = web;
    }

    /**
     * The same, which can also search the web and read its pages: Anthropic does it, and bills the searches.
     *
     * @param sites the only ones that it uses, with their subdomains. All of the web without any
     */
    public AnthropicModel withWeb(String... sites)
    {
        return new AnthropicModel(this.client, this.model, Optional.of(List.of(sites)));
    }

    @Override
    public String answer(AgentQuestion question) throws IOException
    {
        return new Conversation(false).answer(question, _ -> {});
    }

    @Override
    public AgentConversation begin()
    {
        return new Conversation(true);
    }

    private MessageCreateParams requestOf(AgentQuestion question, List<BetaMessageParam> said) throws IOException
    {
        var output = BetaOutputConfig.builder();
        question.properties().effort().ifPresent(effort -> output.effort(BetaOutputConfig.Effort.of(effort.name().toLowerCase(Locale.ROOT))));
        question.schema().ifPresent(schema -> {
            var written = BetaJsonOutputFormat.Schema.builder();
            schema.forEach((name, value) -> written.putAdditionalProperty(name, JsonValue.from(value)));
            output.format(BetaJsonOutputFormat.builder().schema(written.build()).build());
        });
        var request = MessageCreateParams.builder()
            .model(this.model)
            .maxTokens(question.properties().longestAnswer())
            .outputConfig(output.build())
            .messages(said)
            .addUserMessage(question.message())
            /* Another model answers what the safeguards of this one decline */
            .fallbacksDefault()
            .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
        ;
        question.instructions().ifPresent(request::system);
        this.web.ifPresent(sites -> {
            var search = BetaWebSearchTool20260318.builder();
            var fetch = BetaWebFetchTool20260318.builder();
            if (!sites.isEmpty())
            {
                search.allowedDomains(sites);
                fetch.allowedDomains(sites);
            }
            request.addTool(search.build()).addTool(fetch.build());
        });
        var tools = question.allTools();
        tools.forEach(tool -> request.addTool(runnable(tool)));
        /* Each turn has all of those before it */
        if (!tools.isEmpty())
            request.cacheControl(BetaCacheControlEphemeral.builder().build());
        return request.build();
    }

    private static BetaRunnableTool runnable(AgentTool tool)
    {
        var schema = BetaTool.InputSchema.builder();
        tool.schema().forEach((name, value) -> {
            if (!name.equals("type"))
                schema.putAdditionalProperty(name, JsonValue.from(value));
        });
        var definition = BetaTool.builder().name(tool.name()).description(tool.description()).inputSchema(schema.build()).build();
        return BetaRunnableTool.of(definition, input -> BetaToolResultBlockParam.Content.ofString(run(tool, input)));
    }

    private static String run(AgentTool tool, String input)
    {
        try {
            return tool.run(input);
        }
        catch (InterruptedException _) {
            /* The next request stops on it */
            Thread.currentThread().interrupt();
            return "This was stopped";
        }
        catch (IOException e) {
            /* The runner tells the model */
            throw new UncheckedIOException(e.getMessage(), e);
        }
    }

    /** @return the whole turn, once all of it is told */
    private static BetaMessage follow(StreamResponse<BetaRawMessageStreamEvent> turn, Consumer<AgentEvent> listener)
    {
        var whole = BetaMessageAccumulator.create();
        try (turn) {
            turn.stream()
                .peek(whole::accumulate)
                .flatMap(event -> event.contentBlockDelta().stream())
                .flatMap(event -> event.delta().text().stream())
                .forEach(part -> listener.accept(new Text(part.text())));
        }
        var message = whole.message();
        message.content().forEach(part -> {
            part.toolUse().ifPresent(call -> listener.accept(new Call(call.id(), call.name(), inputOf(call._input()))));
            /* The API calls these itself, and has what they returned already */
            part.serverToolUse().ifPresent(call -> {
                listener.accept(new Call(call.id(), call.name().asString(), inputOf(call._input())));
                listener.accept(new Called(call.id(), false));
            });
        });
        return message;
    }

    private static Map<String, Object> inputOf(JsonValue input)
    {
        return Optional.ofNullable(input.convert(INPUT)).orElse(Map.of());
    }

    private static void tellCalled(BetaMessageParam results, Consumer<AgentEvent> listener)
    {
        results.content().flatMap(content -> content.contentBlockParams()).stream()
            .flatMap(List::stream)
            .flatMap(part -> part.toolResult().stream())
            .forEach(result -> listener.accept(new Called(result.toolUseId(), result.isError().orElse(false))));
    }

    private void requireAnswer(BetaMessage message, AgentProperties properties) throws IOException
    {
        var reason = message.stopReason().orElse(BetaStopReason.END_TURN);
        switch (reason.value()) {
            case END_TURN, STOP_SEQUENCE -> {}
            case REFUSAL -> throw NoAnswer.declined(message.stopDetails().flatMap(details -> details.refusal()).flatMap(refusal -> refusal.explanation()));
            case MAX_TOKENS -> throw NoAnswer.tooLong(properties);
            case TOOL_USE, PAUSE_TURN -> throw NoAnswer.tooManyTurns(properties);
            case SCHEMA_ENFORCEMENT_FAILED -> throw NoAnswer.withoutItsFields();
            case MODEL_CONTEXT_WINDOW_EXCEEDED -> throw new IOException("The value, and what the tools returned, are too long for " + this.model);
            case SERVER_TIMEOUT, COMPACTION, _UNKNOWN -> throw NoAnswer.stopped(reason.asString());
        }
    }

    private static List<String> textsOf(BetaMessage message)
    {
        var texts = new ArrayList<String>();
        for (var part : message.content())
        {
            if (part.isText())
                texts.add(part.asText().text());
            else if (!part.isThinking() && !part.isRedactedThinking())
                texts.clear();
        }
        return texts;
    }

    @Override
    public void close()
    {
        this.client.close();
    }

    private final class Conversation implements AgentConversation
    {
        /* When no one follows the answer, it comes at once: the API is asked again if it fails in the middle */
        private final boolean isFollowed;
        /** With the calls, and what they returned. */
        private List<BetaMessageParam> said = List.of();

        private Conversation(boolean isFollowed)
        {
            this.isFollowed = isFollowed;
        }

        @Override
        public String answer(AgentQuestion question, Consumer<AgentEvent> listener) throws IOException
        {
            var runner = AnthropicModel.this.client.beta().messages().toolRunner(ToolRunnerCreateParams.builder()
                .initialMessageParams(AnthropicModel.this.requestOf(question, this.said))
                .maxIterations(question.properties().turns())
                /* On a thread, the API can skip the fallback */
                .thread(false)
                .build());
            var turns = this.turnsOf(runner, listener);
            var last = turns.getLast();
            logger.info("{} answered in {} turn(s): {} tokens read, {} written",
                last.model().asString(),
                turns.size(),
                turns.stream().map(BetaMessage::usage).mapToLong(usage -> usage.inputTokens() + usage.cacheReadInputTokens().orElse(0L) + usage.cacheCreationInputTokens().orElse(0L)).sum(),
                turns.stream().mapToLong(turn -> turn.usage().outputTokens()).sum()
            );
            AnthropicModel.this.requireAnswer(last, question.properties());
            this.said = Stream.concat(runner.params().messages().stream(), Stream.of(last.toParam())).toList();
            var texts = textsOf(last);
            /* The JSON is the last one: what comes before was cut */
            return question.schema().isEmpty() ? String.join("", texts) : texts.isEmpty() ? "" : texts.getLast();
        }

        private List<BetaMessage> turnsOf(BetaToolRunner runner, Consumer<AgentEvent> listener) throws IOException
        {
            var turns = new ArrayList<BetaMessage>();
            try {
                if (!this.isFollowed)
                    runner.forEach(turns::add);
                else
                    for (var turn : runner.streaming())
                    {
                        /* The calls of the former turn are over when the next one starts */
                        runner.lastToolResponse().ifPresent(results -> tellCalled(results, listener));
                        turns.add(follow(turn, listener));
                    }
                return turns;
            }
            catch (AnthropicIoException e) {
                throw new IOException("Anthropic's API can't be reached, or takes too long to answer: " + Optional.ofNullable(e.getCause()).map(Throwable::getMessage).orElse(e.getMessage()), e);
            }
        }
    }
}
