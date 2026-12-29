package com.noleme.flow.connect.module.type;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.actor.accumulator.Accumulator;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.loader.Loader;
import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.module.settings.InputsOf;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.connect.module.type.NodeType.Port;
import com.noleme.flow.slice.Slice;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NodeTypeTest
{
    private static final Choir CHOIR = new Choir();
    private static final FlowTypes TYPES = new FlowTypes(List.of(CHOIR));

    @Test
    void aClassTellsWhatItsStepIs()
    {
        assertEquals(List.of(Kind.FROM, Kind.PIPE, Kind.OPEN, Kind.STREAM, Kind.JOIN, Kind.ACCUMULATE, Kind.SINK, Kind.SLICE), CHOIR.types().stream().map(NodeType::kind).toList());

        assertEquals(List.of(new Port("value", String.class)), type("sing").outputs());
        assertEquals(List.of(), type("sing").inputs());
        assertEquals(List.of(new Port("value", Integer.class)), type("count").outputs());
        assertEquals(List.of(new Port("song", String.class), new Port("times", Integer.class)), type("repeat").inputs());
        assertEquals(List.of(new Port("value", Object.class)), type("gather").inputs());
        assertEquals(List.of(new Port("high", String.class), new Port("low", String.class)), type("voices").outputs());
    }

    @Test
    void eachKindOfClassRuns() throws Exception
    {
        var heard = new ArrayList<String>();
        var flow = TYPES.check(FlowDefinition.ofYaml("""
            steps:
              song:     { type: com.acme.choir.sing, config: { words: la } }
              louder:   { type: com.acme.choir.shout, in: song }
              open:     { type: com.acme.choir.open, in: louder }
              numbers:  { type: com.acme.choir.count, in: open }
              repeated: { type: com.acme.choir.repeat, in: [song, numbers], config: { between: "-" } }
              all:      { type: com.acme.choir.gather, in: repeated }
              hear:     { type: com.acme.choir.hear, in: louder }
              voices:   { type: com.acme.choir.voices, in: song, config: { mark: "!" } }
              result:   { type: flow.collect, in: all, config: { name: result } }
              high:     { type: flow.collect, in: voices.high, config: { name: high } }
              low:      { type: flow.collect, in: voices.low, config: { name: low } }
            """));
        assertEquals(List.of(), flow.problems());

        var output = Flow.createPipeline(flow.build(CHOIR.with(new Conductor(String::toUpperCase, heard)))).run();
        assertEquals("[, la, la-la]", output.get("result"));
        assertEquals("LA!", output.get("high"));
        assertEquals("la!", output.get("low"));
        assertEquals(List.of("LA"), heard);
    }

    @Test
    void whatItsConstructorTakesIsItsSettings()
    {
        var described = TYPES.describe().stream().flatMap(module -> module.types().stream()).filter(type -> type.type().equals("com.acme.choir.voices")).findFirst().orElseThrow();
        assertEquals(
            "{\"type\":\"object\",\"additionalProperties\":false,\"properties\":{\"mark\":{\"type\":\"string\",\"description\":\"What ends a song\"},\"many\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":3,\"default\":1},\"title\":{\"type\":\"string\"}},\"required\":[\"mark\"]}",
            described.settings().toString()
        );

        assertEquals(List.of("voices mark: is missing"), problems("voices", "{}"));
        assertEquals(List.of("voices many: takes 1 to 3, and is given 4"), problems("voices", "{ mark: a, many: 4 }"));
        assertEquals(List.of("voices leader: isn't one of the settings"), problems("voices", "{ mark: a, leader: ada }"));
    }

    @Test
    void whatItsConstructorRefusesIsToldAsAProblem()
    {
        assertEquals(List.of("sing: there are no words"), problems("sing", "{ words: '' }"));
        assertEquals(List.of("voices: a mark is short"), problems("voices", "{ mark: '!!!!' }"));
    }

    @Test
    void onlyAStepThatTakesWhatItsModuleNeedsAsksForIt() throws Exception
    {
        var alone = TYPES.check(FlowDefinition.ofYaml("""
            steps:
              song:   { type: com.acme.choir.sing, config: { words: la } }
              result: { type: flow.collect, in: song, config: { name: result } }
            """));
        assertEquals("la", Flow.createPipeline(alone.build()).run().get("result"));

        var led = TYPES.check(FlowDefinition.ofYaml("""
            steps:
              song:   { type: com.acme.choir.sing, config: { words: la } }
              louder: { type: com.acme.choir.shout, in: song }
            """));
        assertTrue(assertThrows(RuntimeException.class, led::build).getMessage().contains("Conductor"));
    }

    @Test
    void aClassThatCantBeAStepIsRefused()
    {
        assertRefused("isn't public, and flows that are written in Java use it too", Hidden.class);
        assertRefused("is neither a slice nor an actor: it has to implement one itself, such as Transformer", Idle.class);
        assertRefused("has 2 public constructors. It needs one for its settings, with @JsonCreator if there are others", Unclear.class);
        assertRefused("takes the inputs of quers, which isn't one of its texts", Mistyped.class);
        assertThrows(IllegalArgumentException.class, () -> NodeType.of("repeat", "", Repeat.class));
        assertThrows(IllegalArgumentException.class, () -> NodeType.of("shout", "", Shout.class, "song"));

        /* The module needs something else than the one that this step takes */
        var stray = assertThrows(IllegalArgumentException.class, () -> new FlowTypes(List.of(new Stray())));
        assertTrue(stray.getMessage().startsWith("Shout.conductor: "), stray.getMessage());
    }

    private static void assertRefused(String why, Class<?> step)
    {
        assertEquals(step.getName() + " " + why, assertThrows(IllegalArgumentException.class, () -> NodeType.of("x", "", step)).getMessage());
    }

    private static NodeType<Conductor, ?> type(String name)
    {
        return CHOIR.types().stream().filter(type -> type.name().equals(name)).findFirst().orElseThrow();
    }

    /** Those of a step alone, without what it isn't linked to. */
    private static List<String> problems(String type, String config)
    {
        try {
            var in = type("sing").name().equals(type) ? "" : ", in: song";
            var flow = FlowDefinition.ofYaml("steps: { song: { type: com.acme.choir.sing, config: { words: la } }, " + type + ": { type: com.acme.choir." + type + in + ", config: " + config + " } }");
            return TYPES.check(flow).problems().stream().map(Object::toString).toList();
        }
        catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /* Stands for a query that would have its inputs in its text, for a letter */
    public static final class Mistyped implements Extractor<String>
    {
        public Mistyped(String query, @InputsOf("quers") Map<String, Object> inputs) {}

        @Override
        public String extract()
        {
            return "";
        }
    }

    /* Stands for a client: something that a file can't hold */
    public record Conductor(UnaryOperator<String> louder, List<String> heard) {}

    private record Choir() implements FlowModule<Conductor>
    {
        @Override
        public ModuleName name()
        {
            return ModuleName.of("com.acme", "choir");
        }

        @Override
        public String description()
        {
            return "Of a test";
        }

        @Override
        public Class<Conductor> needs()
        {
            return Conductor.class;
        }

        @Override
        public List<NodeType<Conductor, ?>> types()
        {
            return List.of(
                NodeType.of("sing", "Sings", Sing.class),
                NodeType.of("shout", "Makes a song louder", Shout.class),
                NodeType.of("open", "Opens a song", Open.class),
                NodeType.of("count", "Counts up to the length of a song", Count.class),
                NodeType.of("repeat", "Repeats a song", Repeat.class, "song", "times"),
                NodeType.of("gather", "Puts songs together", Gather.class),
                NodeType.of("hear", "Hears a song", Hear.class),
                NodeType.of("voices", "Sings with two voices", Voices.class)
            );
        }
    }

    /* Needs something else than what its step takes */
    private record Stray() implements FlowModule<Thread>
    {
        @Override
        public ModuleName name()
        {
            return ModuleName.of("com.acme", "stray");
        }

        @Override
        public String description()
        {
            return "Of a test";
        }

        @Override
        public Class<Thread> needs()
        {
            return Thread.class;
        }

        @Override
        public List<NodeType<Thread, ?>> types()
        {
            return List.of(NodeType.of("shout", "Makes a song louder", Shout.class));
        }
    }

    public record Sing(String words) implements Extractor<String>
    {
        public Sing
        {
            if (words.isEmpty())
                throw new IllegalArgumentException("there are no words");
        }

        @Override
        public String extract()
        {
            return this.words;
        }
    }

    public record Shout(Conductor conductor) implements Transformer<String, String>
    {
        @Override
        public String transform(String song)
        {
            return this.conductor.louder().apply(song);
        }
    }

    public record Open() implements Transformer<String, InputStream>
    {
        @Override
        public InputStream transform(String song)
        {
            return new ByteArrayInputStream(song.getBytes());
        }
    }

    public record Count() implements Transformer<InputStream, Generator<Integer>>
    {
        @Override
        public Generator<Integer> transform(InputStream song) throws Exception
        {
            var numbers = IntStream.rangeClosed(0, song.readAllBytes().length).iterator();
            return () -> numbers.hasNext() ? Next.item(numbers.next()) : Next.end();
        }
    }

    public record Repeat(String between) implements BiTransformer<String, Integer, String>
    {
        @Override
        public String transform(String song, Integer times)
        {
            return String.join(this.between, Collections.nCopies(times, song));
        }
    }

    public record Gather<I>() implements Accumulator<I, String>
    {
        @Override
        public String accumulate(Collection<I> songs)
        {
            return songs.toString();
        }
    }

    public record Hear(Conductor conductor) implements Loader<String>
    {
        @Override
        public void load(String song)
        {
            this.conductor.heard().add(song);
        }
    }

    /* A slice, which can also be made with a function: a file uses the other constructor */
    public static final class Voices extends Slice<FlowOut<String>, Voices.Both>
    {
        private final UnaryOperator<String> louder;
        private final UnaryOperator<String> end;

        public record Both(FlowOut<String> high, FlowOut<String> low) {}

        public Voices(UnaryOperator<String> louder, UnaryOperator<String> end)
        {
            super("voices");
            this.louder = louder;
            this.end = end;
        }

        @JsonCreator
        public Voices(
            Conductor conductor,
            @JsonPropertyDescription("What ends a song") String mark,
            @JsonProperty(defaultValue = "1") @Limits(min = 1, max = 3) int many,
            Optional<String> title
        )
        {
            this(song -> conductor.louder().apply(song), song -> title.map(text -> text + ": ").orElse("") + song + mark.repeat(many));
            if (mark.length() > 3)
                throw new IllegalArgumentException("a mark is short");
        }

        @Override
        protected Both define(FlowOut<String> song)
        {
            return new Both(song.pipe(words -> this.end.apply(this.louder.apply(words))), song.pipe(this.end::apply));
        }
    }

    private record Hidden() implements Loader<String>
    {
        @Override
        public void load(String song) {}
    }

    public record Idle() {}

    public static final class Unclear implements Loader<String>
    {
        public Unclear() {}

        public Unclear(String words) {}

        @Override
        public void load(String song) {}
    }
}
