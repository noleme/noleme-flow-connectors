package com.noleme.flow.connect.module.internal.settings;

import com.fasterxml.jackson.annotation.JsonClassDescription;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeInfo.Id;
import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.internal.settings.Settings.Read;
import com.noleme.flow.connect.module.internal.settings.Settings.Refused;
import com.noleme.flow.connect.module.settings.Limits;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SettingsTest
{
    @Test
    void theDefaultInstanceOfARecordHasItsDefaults()
    {
        assertEquals("""
            {"type":"object","additionalProperties":false,"properties":{\
            "pause":{"type":"string","format":"duration","default":"PT0.2S"},\
            "from":{"type":"string","format":"uri","default":"https://site.example/"},\
            "attempts":{"type":"integer","minimum":1,"default":4},\
            "words":{"type":"array","items":{"type":"string"},"default":["a","b"]},\
            "after":{"type":"string","format":"duration","default":"PT1M"},\
            "note":{"type":"string"}}}""", Formats.JSON.writeValueAsString(Schemas.of(Manners.class)));
    }

    @Test
    void whatAFileLeavesOutIsAsInTheDefaultInstance()
    {
        assertEquals(new Read<>(Manners.DEFAULT), Settings.read(Manners.class, null));
        assertEquals(new Read<>(new Manners(Duration.ofMillis(200), Manners.DEFAULT.from(), 9, List.of("a", "b"), Optional.of(Duration.ofMinutes(1)), Optional.of("mine"))),
            Settings.read(Manners.class, Formats.JSON.createObjectNode().put("attempts", 9).put("note", "mine")));
    }

    @Test
    void aSettingCanBeOneOfSeveralRecords()
    {
        assertEquals("""
            {"type":"object","additionalProperties":false,"properties":{\
            "by":{"type":"object","oneOf":[\
            {"type":"object","additionalProperties":false,"properties":{"on":{"const":"ROAD"},"wheels":{"type":"integer","default":4}},"required":["on"],"description":"By car"},\
            {"type":"object","additionalProperties":false,"properties":{"on":{"const":"RAIL"},"line":{"type":"string"}},"required":["on","line"]}]}},\
            "required":["by"]}""", Formats.JSON.writeValueAsString(Schemas.of(Trip.class)));

        assertEquals(new Read<>(new Trip(new Road(4))), trip("{\"by\": {\"on\": \"ROAD\"}}"));
        assertEquals(new Read<>(new Trip(new Rail("A"))), trip("{\"by\": {\"line\": \"A\", \"on\": \"RAIL\"}}"));
        assertEquals("by.on is missing: it's one of ROAD, RAIL", problem("{\"by\": {\"line\": \"A\"}}"));
        assertEquals("by.on takes one of ROAD, RAIL, and is given SEA", problem("{\"by\": {\"on\": \"SEA\"}}"));
        assertEquals("by.line isn't one of the settings", problem("{\"by\": {\"on\": \"ROAD\", \"line\": \"A\"}}"));
        assertEquals("by.line is missing", problem("{\"by\": {\"on\": \"RAIL\"}}"));
        assertEquals("by takes settings of its own, and is given ROAD", problem("{\"by\": \"ROAD\"}"));
        assertEquals("by a line has a name", problem("{\"by\": {\"on\": \"RAIL\", \"line\": \"\"}}"));
    }

    private static Settings<Trip> trip(String json)
    {
        return Settings.read(Trip.class, (ObjectNode) Formats.JSON.readTree(json));
    }

    private static String problem(String json)
    {
        var problems = ((Refused<Trip>) trip(json)).problems();
        assertEquals(1, problems.size(), problems.toString());
        return problems.getFirst().setting().orElseThrow() + " " + problems.getFirst().message();
    }

    public record Trip(Way by) {}

    @JsonTypeInfo(use = Id.NAME, property = "on")
    @JsonSubTypes({@Type(value = Road.class, name = "ROAD"), @Type(value = Rail.class, name = "RAIL")})
    public sealed interface Way {}

    @JsonClassDescription("By car")
    public record Road(@JsonProperty(defaultValue = "4") int wheels) implements Way {}

    public record Rail(String line) implements Way
    {
        public Rail
        {
            if (line.isEmpty())
                throw new IllegalArgumentException("a line has a name");
        }
    }

    public record Manners(Duration pause, URI from, @Limits(min = 1) int attempts, List<String> words, Optional<Duration> after, Optional<String> note)
    {
        public static final Manners DEFAULT = new Manners(Duration.ofMillis(200), URI.create("https://site.example/"), 4, List.of("a", "b"), Optional.of(Duration.ofMinutes(1)), Optional.empty());
    }
}
