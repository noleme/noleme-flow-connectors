package com.noleme.flow.connect.samples;

import com.noleme.flow.connect.agent.Agent;
import com.noleme.flow.connect.agent.model.AgentConversation;
import com.noleme.flow.connect.agent.model.AgentEvent;
import com.noleme.flow.connect.agent.model.AgentModel;
import com.noleme.flow.connect.agent.model.AgentQuestion;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AgentSamplesTest
{
    @Test
    void requests() throws Exception
    {
        var requests = AgentSamples.requests(new Agent((FakeModel) _ -> "{\"customer\":\"Ada\",\"order\":12,\"wants\":\"refund\"}"), List.of("My mug is broken", "So is mine"));
        var ada = Map.of("customer", "Ada", "order", 12L, "wants", "refund");
        assertEquals(List.of(ada, ada), Runner.SERIAL.run(requests).get(requests));
    }

    @Test
    void answer() throws Exception
    {
        var agent = new Agent((FakeModel) question -> "We have " + question.tools().getFirst().run("{\"product\":\"mug\"}") + " left.");
        var told = AgentSamples.answer(agent, "Do you still have mugs?", product -> product.equals("mug") ? 7 : 0);
        assertEquals("We have 7 left.", Runner.SERIAL.run(told).get(told));
    }

    @Test
    void chat() throws Exception
    {
        var page = new StringBuilder();
        AgentSamples.chat((FakeModel) question -> "About " + question.message() + ". ", List.of("mugs", "plates"), page::append);
        assertEquals("About mugs. About plates. ", page.toString());
    }

    /** Stands for a provider: no model is asked. */
    @FunctionalInterface
    private interface FakeModel extends AgentModel
    {
        @Override
        String answer(AgentQuestion question) throws Exception;

        @Override
        default AgentConversation begin()
        {
            return (question, listener) -> {
                var answer = this.answer(question);
                listener.accept(new AgentEvent.Text(answer));
                return answer;
            };
        }

        @Override
        default void close() {}
    }
}
