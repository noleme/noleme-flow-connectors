package com.noleme.flow.playground.api.mcp;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.engine.chat.Chats;
import com.noleme.flow.playground.engine.chat.assistant.Assistant;
import io.quarkiverse.mcp.server.GlobalGuardrail;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolInputGuardrail;
import io.quarkiverse.mcp.server.ToolManager.ToolAnnotations;
import io.smallrye.mutiny.Uni;
import io.vertx.core.http.HttpServerRequest;
import jakarta.inject.Singleton;

/**
 * Holds the calls that come from a chat, unless they only read, until someone agrees in the page. Any other agent has its own way to ask.
 */
@Singleton
@GlobalGuardrail
final class ChatGuard implements ToolInputGuardrail
{
    private final HttpServerRequest request;
    private final Chats chats;

    ChatGuard(HttpServerRequest request, Chats chats)
    {
        this.request = request;
        this.chats = chats;
    }

    @Override
    public Uni<Void> applyAsync(ToolInputContext context)
    {
        var pass = this.request.getHeader(Assistant.PASS);
        if (pass == null || context.getTool().annotations().map(ToolAnnotations::readOnlyHint).orElse(false))
            return Uni.createFrom().voidItem();
        return this.chats.ask(pass, context.getTool().name(), Formats.JSON.readTree(context.getArguments().encode())).onItem().transformToUni(isAllowed -> isAllowed
            ? Uni.createFrom().voidItem()
            : Uni.createFrom().failure(new ToolCallException("The person said no to this call. Don't try it again in another way: ask what they want instead"))
        );
    }
}
