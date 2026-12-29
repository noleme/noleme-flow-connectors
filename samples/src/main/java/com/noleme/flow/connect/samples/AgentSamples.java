package com.noleme.flow.connect.samples;

import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.noleme.flow.Flow;
import com.noleme.flow.connect.agent.Agent;
import com.noleme.flow.connect.agent.AgentField;
import com.noleme.flow.connect.agent.AgentField.Type;
import com.noleme.flow.connect.agent.AgentProperties;
import com.noleme.flow.connect.agent.AgentTask;
import com.noleme.flow.connect.agent.FlowAgent;
import com.noleme.flow.connect.agent.model.AgentEvent;
import com.noleme.flow.connect.agent.model.AgentModel;
import com.noleme.flow.connect.agent.model.AgentQuestion;
import com.noleme.flow.connect.agent.model.AnthropicModel;
import com.noleme.flow.connect.agent.model.ClaudeCodeModel;
import com.noleme.flow.connect.agent.model.ClaudeCodeProperties;
import com.noleme.flow.connect.agent.model.OpenAiModel;
import com.noleme.flow.connect.agent.model.OpenAiProperties;
import com.noleme.flow.connect.agent.tool.AgentServer;
import com.noleme.flow.connect.agent.tool.AgentTool;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.io.output.Recipient;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

final class AgentSamples
{
    private AgentSamples() {}

    static Agent atAnthropic()
    {
        return new Agent(new AnthropicModel(AnthropicOkHttpClient.fromEnv(), "claude-opus-5-6"));
    }

    static Agent atOpenAi(String key, String model)
    {
        return new Agent(new OpenAiModel(OpenAiProperties.DEFAULT, Optional.of(key), model));
    }

    static Agent onThisMachine(String model)
    {
        var ollama = OpenAiProperties.compatible(URI.create("http://localhost:11434/v1"));
        return new Agent(new OpenAiModel(ollama, Optional.empty(), model));
    }

    static Agent withClaudeCode()
    {
        return new Agent(new ClaudeCodeModel(ClaudeCodeProperties.DEFAULT, Optional.empty()));
    }

    /**
     * What customers ask for in their letters, four letters at a time.
     */
    static Recipient<List<Map<String, Object>>> requests(Agent agent, List<String> letters)
    {
        var task = AgentTask.of("This is a letter to a shop. Find what the customer asks for.");
        var fields = List.of(
            AgentField.of("customer", Type.TEXT, "The name of the customer"),
            AgentField.of("order", Type.INTEGER, "The number of the order that it is about"),
            AgentField.ofChoices("wants", "What the customer asks for", "refund", "exchange", "answer")
        );
        return Flow.from(() -> letters)
            .stream(IterableGenerator::new).setMaxParallelism(4)
            .pipe(FlowAgent.extract(agent, task, fields))
            .accumulate(List::copyOf)
            .collect()
        ;
    }

    /**
     * An answer to a letter, which can depend on what is left in the warehouse.
     */
    static Recipient<String> answer(Agent agent, String letter, Function<String, Integer> stock)
    {
        var product = AgentField.of("product", Type.TEXT, "The name of the product, as in the catalogue");
        var left = AgentTool.of("stock", "Tells how many of a product are left in the warehouse", List.of(product), asked -> "" + stock.apply((String) asked.get("product")));
        var task = AgentTask.of("Answer this letter from a customer.")
            .withInstructions("You work for a shop that sells mugs. Be kind, and never promise a date.")
            .withTools(left);

        return Flow.from(() -> letter).pipe(FlowAgent.ask(agent, task)).collect();
    }

    static Agent withTickets(AnthropicModel model, String token)
    {
        var tickets = new AgentServer("tickets", URI.create("https://tickets.example.org/mcp"), Map.of("Authorization", "Bearer " + token), Optional.of(List.of("search")), Duration.ofSeconds(30));
        return new Agent(model, tickets);
    }

    /**
     * What is known about a problem, from the tickets of a team.
     */
    static Recipient<String> known(Agent agent, String problem)
    {
        var task = AgentTask.of("Has this happened before? Tell which tickets are about it.").withServers("tickets");

        return Flow.from(() -> problem).pipe(FlowAgent.ask(agent, task)).collect();
    }

    /**
     * Answers questions that follow from each other, and shows the answers as they come.
     */
    static void chat(AgentModel model, List<String> questions, Consumer<String> page) throws Exception
    {
        var conversation = model.begin();
        for (var question : questions)
        {
            var asked = new AgentQuestion(Optional.of("You help the customers of a shop."), question, List.of(), List.of(), Optional.empty(), AgentProperties.DEFAULT);
            conversation.answer(asked, event -> {
                if (event instanceof AgentEvent.Text(var text))
                    page.accept(text);
            });
        }
    }
}
