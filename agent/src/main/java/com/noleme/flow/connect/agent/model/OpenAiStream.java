package com.noleme.flow.connect.agent.model;

import com.noleme.flow.connect.agent.model.AgentEvent.Text;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.net.http.HttpHeaders;
import java.net.http.HttpResponse.BodyHandler;
import java.net.http.HttpResponse.BodySubscribers;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Flow.Subscriber;
import java.util.concurrent.Flow.Subscription;
import java.util.function.Consumer;

/**
 * A turn in the format of OpenAI that comes in parts. Its text is told as it comes. Once they are all there, they make what comes at once
 * otherwise.
 */
final class OpenAiStream implements Subscriber<String>
{
    private final Consumer<AgentEvent> listener;
    private final ObjectNode whole = JSON.createObjectNode();
    private final ObjectNode choice = this.whole.putArray("choices").addObject();
    private final ObjectNode message = this.choice.putObject("message").put("role", "assistant").putNull("content");

    private static final String DATA = "data:";
    private static final JsonMapper JSON = new JsonMapper();

    private OpenAiStream(Consumer<AgentEvent> listener)
    {
        this.listener = listener;
    }

    /** For any answer: a refusal comes at once, and so does the whole turn if it isn't asked for in parts. */
    static BodyHandler<String> orWhole(Consumer<AgentEvent> listener)
    {
        return answer -> isOne(answer.headers())
            ? BodySubscribers.fromLineSubscriber(new OpenAiStream(listener), stream -> stream.whole.toString(), StandardCharsets.UTF_8, null)
            : BodySubscribers.ofString(StandardCharsets.UTF_8)
        ;
    }

    static boolean isOne(HttpHeaders answer)
    {
        return answer.firstValue("Content-Type").orElse("").startsWith("text/event-stream");
    }

    @Override
    public void onSubscribe(Subscription subscription)
    {
        subscription.request(Long.MAX_VALUE);
    }

    @Override
    public void onNext(String line)
    {
        var data = line.startsWith(DATA) ? line.substring(DATA.length()).strip() : "";
        if (data.isEmpty() || data.equals("[DONE]"))
            return;
        try {
            this.add(JSON.readTree(data));
        }
        catch (JacksonException _) {
            this.whole.putObject("error").put("message", "a part of it isn't in JSON");
        }
    }

    private void add(JsonNode part)
    {
        for (var name : new String[] {"model", "usage", "error"})
            if (part.hasNonNull(name))
                this.whole.set(name, part.get(name));
        var from = part.at("/choices/0");
        if (from.hasNonNull("finish_reason"))
            this.choice.set("finish_reason", from.get("finish_reason"));

        var delta = from.path("delta");
        var text = delta.path("content").asString("");
        if (!text.isEmpty())
        {
            append(this.message, "content", text);
            this.listener.accept(new Text(text));
        }
        append(this.message, "refusal", delta.path("refusal").asString(""));
        delta.path("tool_calls").forEach(this::addCall);
    }

    /* Some servers number all calls 0, or give them no id: only the first part of a call has its name */
    private void addCall(JsonNode part)
    {
        var calls = this.message.withArray("tool_calls");
        var name = part.at("/function/name").asString("");
        if (!name.isEmpty())
            calls.addObject().put("id", part.path("id").asString("")).put("type", "function").putObject("function").put("name", name).put("arguments", "");
        if (!calls.isEmpty())
            append((ObjectNode) calls.get(calls.size() - 1).get("function"), "arguments", part.at("/function/arguments").asString(""));
    }

    private static void append(ObjectNode to, String name, String more)
    {
        if (!more.isEmpty())
            to.put(name, to.path(name).asString("") + more);
    }

    @Override
    public void onError(Throwable error)
    {
        /* Whoever waits for the answer is told */
    }

    @Override
    public void onComplete() {}
}
