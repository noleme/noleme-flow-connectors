package com.noleme.flow.playground.sample;

import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ListsTest
{
    private static final Map<String, String> OF_THE_APPLICATION = Map.of("flows[0].title", "a", "flows[0].file", "a.yml", "flows[1].title", "b", "flows[2].title", "c", "flows-too[0]", "d");

    @Test
    void theOneOfTheNearestFileIsWhole()
    {
        assertEquals(List.of("mine"), nearest(List.of("mine", "b", "c"), OF_THE_APPLICATION, Map.of("flows[0].title", "mine", "flows[0].file", "mine.yml")));
        assertEquals(List.of("1", "2", "3", "4"), nearest(List.of("1", "2", "3", "4"), OF_THE_APPLICATION, Map.of("flows[0]", "1", "flows[1]", "2", "flows[2]", "3", "flows[3]", "4")));
        assertEquals(List.of("a", "b", "c"), nearest(List.of("a", "b", "c"), OF_THE_APPLICATION, Map.of("other", "1")));
        assertEquals(List.of(), nearest(List.of(), Map.of(), Map.of()));
    }

    private static List<String> nearest(List<String> merged, Map<String, String> ofTheApplication, Map<String, String> nextToIt)
    {
        var config = new SmallRyeConfigBuilder().withSources(new PropertiesConfigSource(ofTheApplication, "inside", 100), new PropertiesConfigSource(nextToIt, "outside", 200)).build();
        return Lists.nearest(config, "flows", merged);
    }
}
