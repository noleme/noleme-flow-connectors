package com.noleme.flow.connect.agent.tool;

import com.noleme.flow.connect.agent.AgentField;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Something that an agent can do, or look up. The model chooses when to call it, and what to give it. It runs here.
 *
 * @param description what it does and when to use it: this is all that the model knows about it
 * @param schema the JSON Schema of what it takes, which is an object
 */
public record AgentTool(String name, String description, Map<String, Object> schema, Call call)
{
    /* What every API takes */
    private static final Pattern NAME = Pattern.compile("[a-zA-Z0-9_-]{1,64}");
    private static final TypeReference<Map<String, Object>> INPUT = new TypeReference<>() {};
    private static final JsonMapper JSON = new JsonMapper();
    private static final Logger logger = LoggerFactory.getLogger(AgentTool.class);

    public AgentTool
    {
        if (!NAME.matcher(name).matches())
            throw new IllegalArgumentException("'" + name + "' can't be the name of a tool: it takes up to 64 letters, digits, - and _");
    }

    /** A tool that takes these fields. One that the model doesn't know is null. */
    public static AgentTool of(String name, String description, List<AgentField> fields, Call call)
    {
        return new AgentTool(name, description, AgentField.schemaOf(fields), input -> call.call(AgentField.read(input, fields)));
    }

    /**
     * Calls it with an input in JSON.
     *
     * @throws IOException if it fails, with the reason: the model is told, and can do something else
     */
    public String run(String input) throws IOException, InterruptedException
    {
        try {
            return this.call.call(input.isBlank() ? Map.of() : JSON.readValue(input, INPUT));
        }
        catch (InterruptedException e) {
            throw e;
        }
        catch (Exception e) {
            if (Thread.interrupted())
                throw new InterruptedException("stopped while " + this.name + " was running");
            logger.warn("The tool {} failed, and the model is told why", this.name, e);
            throw new IOException(e.getMessage(), e);
        }
    }

    @FunctionalInterface
    public interface Call
    {
        /**
         * @param input what the model gives. It can be anything: check it before it is used
         * @return what the model reads
         */
        String call(Map<String, Object> input) throws Exception;
    }
}
