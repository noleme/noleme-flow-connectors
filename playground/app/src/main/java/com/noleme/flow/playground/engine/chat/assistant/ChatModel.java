package com.noleme.flow.playground.engine.chat.assistant;

import com.noleme.flow.connect.agent.AgentApi;
import com.noleme.flow.connect.agent.provider.Provider;
import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.playground.engine.chat.ChatProperties;
import com.noleme.flow.playground.engine.config.ConfigTree;
import tools.jackson.databind.node.ObjectNode;

/**
 * The model that answers in the chats, of those under {@code playground.chat.models}. Each has the settings of the {@code model} of a
 * connection of the type {@code agent}.
 */
public final class ChatModel
{
    private static final String MODELS = "playground.chat.models";

    private ChatModel() {}

    /** @throws IllegalStateException if there is no such model, or if its settings are wrong */
    public static Provider of(ChatProperties properties)
    {
        var name = properties.model();
        var models = ConfigTree.of(properties.models());
        if (!(models.get(name) instanceof ObjectNode settings))
            throw new IllegalStateException("playground.chat.model is " + name + ", which isn't in " + MODELS + ". There is " + String.join(", ", models.propertyNames()));
        var api = Formats.JSON.createObjectNode();
        api.set("model", settings);
        try {
            return Formats.settings(AgentApi.class, api).model();
        }
        catch (InvalidFlow e) {
            throw new IllegalStateException(MODELS + "." + name + " can't be used: " + e.getMessage(), e);
        }
    }
}
