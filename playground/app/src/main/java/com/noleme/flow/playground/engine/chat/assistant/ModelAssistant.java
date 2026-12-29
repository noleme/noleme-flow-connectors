package com.noleme.flow.playground.engine.chat.assistant;

import com.noleme.flow.connect.agent.AgentProperties;
import com.noleme.flow.connect.agent.model.AgentConversation;
import com.noleme.flow.connect.agent.model.AgentEvent;
import com.noleme.flow.connect.agent.model.AgentModel;
import com.noleme.flow.connect.agent.model.AgentQuestion;
import com.noleme.flow.connect.agent.tool.AgentServer;
import com.noleme.flow.connect.agent.tool.ServerTools;
import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.engine.chat.ChatProperties;
import com.noleme.flow.playground.engine.chat.Said;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A model of the {@code agent} connector, from any provider.
 */
public final class ModelAssistant implements Assistant
{
    private final Supplier<AgentModel> opening;
    private final ChatProperties properties;
    private final String instructions;
    private final Supplier<URI> tools;
    private Optional<AgentModel> model = Optional.empty();

    private static final String SERVER = "playground";
    /* An answer has a time limit, which comes first */
    private static final int TURNS = 1_000;

    /**
     * @param opening called for the first question: there may be no key
     * @param tools the address of the MCP server, once it has one
     */
    public ModelAssistant(Supplier<AgentModel> opening, ChatProperties properties, String instructions, Supplier<URI> tools)
    {
        this.opening = opening;
        this.properties = properties;
        this.instructions = instructions;
        this.tools = tools;
    }

    @Override
    public Conversation begin(String pass)
    {
        return new Session(new AgentServer(SERVER, this.tools.get(), Map.of(PASS, pass), Optional.empty(), this.properties.toolTimeout()));
    }

    private synchronized AgentModel model()
    {
        if (this.model.isEmpty())
            this.model = Optional.of(this.opening.get());
        return this.model.get();
    }

    @Override
    public synchronized void close()
    {
        this.model.ifPresent(AgentModel::close);
    }

    private final class Session implements Conversation
    {
        private final AgentServer server;
        private Optional<AgentConversation> conversation = Optional.empty();

        private Session(AgentServer server)
        {
            this.server = server;
        }

        @Override
        public void answer(String question, Consumer<Said> page) throws Exception
        {
            if (this.conversation.isEmpty())
                this.conversation = Optional.of(ModelAssistant.this.model().begin());
            var properties = ModelAssistant.this.properties;
            var limits = new AgentProperties(properties.effort(), properties.maxTokens(), TURNS);
            try (var tools = new ServerTools(this.server)) {
                var asked = new AgentQuestion(Optional.of(ModelAssistant.this.instructions), question, List.of(), List.of(tools), Optional.empty(), limits);
                this.conversation.get().answer(asked, event -> page.accept(saidOf(event)));
            }
        }

        private static Said saidOf(AgentEvent event)
        {
            return switch (event) {
                case AgentEvent.Text(var text) -> new Said.Text(text);
                /* As the page and the server name it */
                case AgentEvent.Call(var id, var tool, var input) -> new Said.Call(id, tool.replaceFirst("^" + SERVER + "_", ""), Formats.JSON.valueToTree(input));
                case AgentEvent.Called(var id, var isFailed) -> new Said.Called(id, isFailed);
            };
        }
    }
}
