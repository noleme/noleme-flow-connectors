package com.noleme.flow.connect.agent;

import com.noleme.flow.connect.agent.AgentField.Type;
import com.noleme.flow.connect.agent.model.AgentConversation;
import com.noleme.flow.connect.agent.model.AgentModel;
import com.noleme.flow.connect.agent.model.AgentQuestion;
import com.noleme.flow.connect.agent.tool.AgentServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowAgentTest
{
    private static final List<AgentField> FIELDS = List.of(
        AgentField.of("customer", Type.TEXT, "Who writes"),
        AgentField.of("amount", Type.NUMBER, "In euros"),
        AgentField.of("count", Type.INTEGER, "How many"),
        AgentField.of("due", Type.DATE, "When it has to be paid"),
        AgentField.of("late", Type.BOOLEAN, "Whether it's late"),
        AgentField.ofChoices("tone", "How it sounds", "kind", "angry"),
        AgentField.of("products", Type.TEXT, "What it is about").whichIsAList()
    );
    private static final String ANSWER = "{\"amount\":1234.56,\"customer\":\"Ada\",\"count\":3,\"due\":\"2026-12-31\",\"late\":null,\"tone\":\"kind\",\"products\":[\"mug\",\"tea\"]}";

    @Test
    void asksAboutAValue() throws Exception
    {
        var model = new Parrot("It rains");
        var task = AgentTask.of("Sum it up").withInstructions("Be brief");
        assertEquals("It rains", FlowAgent.ask(new Agent(model), task).transform("A long report"));

        var asked = model.asked.getFirst();
        assertEquals(Optional.of("Be brief"), asked.instructions());
        assertTrue(asked.message().startsWith("Sum it up\n") && asked.message().endsWith("<value>\nA long report\n</value>"), asked.message());
        assertTrue(asked.schema().isEmpty() && asked.tools().isEmpty());
    }

    @Test
    void extractsAnItem() throws Exception
    {
        var model = new Parrot(ANSWER);
        var item = FlowAgent.extract(new Agent(model), AgentTask.of("Read this letter"), FIELDS).transform("Dear all");
        assertEquals("{customer=Ada, amount=1234.56, count=3, due=2026-12-31, late=null, tone=kind, products=[mug, tea]}", item.toString());

        var schema = model.asked.getFirst().schema().orElseThrow();
        assertEquals("[type, properties, required, additionalProperties]", schema.keySet().toString());
        assertEquals(List.of("customer", "amount", "count", "due", "late", "tone", "products"), schema.get("required"));
        var properties = schema.get("properties").toString();
        assertTrue(properties.contains("tone={description=How it sounds, anyOf=[{type=string, enum=[kind, angry]}, {type=null}]}"), properties);
        assertTrue(properties.contains("products={description=What it is about, type=array, items={type=string}}"), properties);
    }

    /* Not every server makes sure that the answer has the fields */
    @Test
    void anAnswerIsChecked()
    {
        assertEquals("customer is missing", whyNot("{}"));
        assertEquals("tone can't be sad", whyNot(ANSWER.replace("\"kind\"", "\"sad\"")));
        assertEquals("products isn't a list", whyNot(ANSWER.replace("[\"mug\",\"tea\"]", "\"mug\"")));
        whyNot(ANSWER.replace("1234.56", "\"a lot\""));
        whyNot(ANSWER.replace("2026-12-31", "tomorrow"));
        whyNot("Sure! Here it is");
        whyNot("");
        whyNot("null");
    }

    @Test
    void refusesWhatCannotWork()
    {
        var agent = new Agent(new Parrot(""), server("tickets"));
        assertEquals("the connection has no MCP server named wiki. It has tickets", assertThrows(IllegalArgumentException.class, () -> FlowAgent.ask(agent, AgentTask.of("Check it").withServers("wiki")).transform("a value")).getMessage());
        assertThrows(IllegalArgumentException.class, () -> new Agent(new Parrot(""), server("a"), server("a")));
        assertThrows(IllegalArgumentException.class, () -> AgentTask.of(" "));
        assertThrows(IllegalArgumentException.class, () -> new AgentField("price", Type.NUMBER, Optional.empty(), Optional.of(List.of("1")), false));
        var twice = List.of(AgentField.of("a", Type.TEXT, ""), AgentField.of("a", Type.DATE, ""));
        assertThrows(IllegalArgumentException.class, () -> FlowAgent.extract(agent, AgentTask.of("Read it"), twice));
        assertThrows(IllegalArgumentException.class, () -> FlowAgent.extract(agent, AgentTask.of("Read it"), List.of()));
    }

    private static String whyNot(String answer)
    {
        var error = assertThrows(IOException.class, () -> FlowAgent.extract(new Agent(new Parrot(answer)), AgentTask.of("Read it"), FIELDS).transform("Dear all"));
        var start = "The answer doesn't have the fields that it was asked for: ";
        assertTrue(error.getMessage().startsWith(start), error.getMessage());
        return error.getMessage().substring(start.length());
    }

    private static AgentServer server(String name)
    {
        return new AgentServer(name, URI.create("http://localhost/mcp"), Map.of(), Optional.empty(), Duration.ofSeconds(1));
    }

    /** A model that always says the same. */
    private static final class Parrot implements AgentModel
    {
        private final String answer;
        private final List<AgentQuestion> asked = new ArrayList<>();

        private Parrot(String answer)
        {
            this.answer = answer;
        }

        @Override
        public String answer(AgentQuestion question)
        {
            this.asked.add(question);
            return this.answer;
        }

        @Override
        public AgentConversation begin()
        {
            return (question, _) -> this.answer(question);
        }

        @Override
        public void close() {}
    }
}
