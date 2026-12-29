package com.noleme.flow.connect.samples;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.type.NodeType;

import java.util.List;

/**
 * A module of an application, with a single type of step.
 */
public record CallsModule() implements FlowModule<None>
{
    public record Greeting(
        @JsonPropertyDescription("Who is called") String name,
        @JsonPropertyDescription("How many times") @JsonProperty(defaultValue = "1") int times
    ) implements Extractor<String>
    {
        @Override
        public String extract()
        {
            return ("hello " + this.name + "\n").repeat(this.times);
        }
    }

    @Override
    public ModuleName name()
    {
        return ModuleName.of("com.acme", "calls");
    }

    @Override
    public String description()
    {
        return "Calls people";
    }

    @Override
    public Class<None> needs()
    {
        return None.class;
    }

    @Override
    public List<NodeType<None, ?>> types()
    {
        return List.of(
            NodeType.of("greeting", "What to say", Greeting.class)
        );
    }
}
