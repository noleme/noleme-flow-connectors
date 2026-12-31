package com.noleme.flow.connect.module.graph;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.Concurrency;
import com.noleme.flow.DeadLetter;
import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.ParallelOptions;
import com.noleme.flow.Wrapper;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.description.Inside;
import com.noleme.flow.connect.module.description.ModuleDescription;
import com.noleme.flow.connect.module.description.RunInput;
import com.noleme.flow.connect.module.description.TypeDescription;
import com.noleme.flow.connect.module.description.WrapperDescription;
import com.noleme.flow.connect.module.internal.settings.Schemas;
import com.noleme.flow.connect.module.item.Failed;
import com.noleme.flow.connect.module.run.Pace;
import com.noleme.flow.connect.module.run.StepPath;
import com.noleme.flow.connect.module.run.Watcher;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.settings.Secret;
import com.noleme.flow.connect.module.type.ConnectionType;
import com.noleme.flow.connect.module.type.Kind;
import com.noleme.flow.connect.module.type.NodeType;
import com.noleme.flow.connect.module.type.NodeType.Port;
import com.noleme.flow.connect.module.type.WrapperType;
import com.noleme.flow.io.input.Input;
import com.noleme.flow.listener.FlowEvent;
import com.noleme.flow.listener.FlowListener;
import com.noleme.flow.slice.Slice;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import tools.jackson.databind.JsonNode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowTypesTest
{
    private static final Words WORDS = new Words(name("words"));
    private static final Words OTHERS = new Words(name("others"));
    private static final FlowTypes TYPES = new FlowTypes(List.of(WORDS, OTHERS));

    private static final String GREETING = """
        steps:
          text:   { type: flow.input-string, config: { key: text } }
          split:  { type: words.split, in: text, config: { separator: " " }, maxParallelism: 4 }
          sides:  { type: words.by-length, in: split, config: { longest: 3 } }
          shout:  { type: words.greet, in: sides.right }
          all:    { type: flow.all, in: shout }
          result: { type: flow.collect, in: all, config: { name: result } }
        """;

    private static final String INPUTS = """
        steps:
          a:       { type: flow.input-string, config: { key: who, example: ada, description: Is greeted } }
          again:   { type: flow.input-string, config: { key: who, example: ada, description: Is greeted } }
          b:       { type: flow.input-number, config: { key: times, default: 2, min: 1, max: 9.5 } }
          c:       { type: flow.input-date, config: { key: day, default: 2026-12-25 } }
          d:       { type: flow.input-choice, config: { key: tone, choices: [loud, low], default: low } }
          greeted: { type: flow.collect, in: a, config: { name: greeted } }
          other:   { type: flow.collect, in: b, config: { name: other } }
        """;

    private static final String CONNECTED = """
        connections:
          backup: { type: shelf, config: { place: attic, key: { secret: ATTIC } } }
        steps:
          at:     { type: shelf.at, config: { name: hammer } }
          found:  { type: shelf.find, connection: store, in: at }
          copied: { type: shelf.find, connection: backup, in: at }
          a:      { type: flow.collect, in: found, config: { name: found } }
          b:      { type: flow.collect, in: copied, config: { name: copied } }
        """;

    /* The case that made modules hold no resource: a definition and types that are shared, and a client for each runtime */
    @Test
    void eachRuntimeHasItsOwnResource() throws Exception
    {
        var flow = read(GREETING);
        List<Callable<Object>> runs = IntStream.range(0, 50).<Callable<Object>>mapToObj(i -> () -> Flow
            .createParallel(Concurrency.of(4), TYPES.check(flow).build(WORDS.with(new Greeter("hello" + i))))
            .run(Input.of("text", "a world of streams"))
            .get("result")
        ).toList();

        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var results = threads.invokeAll(runs);
            for (int i = 0; i < 50; i++)
                assertEquals(List.of("hello" + i + " world", "hello" + i + " streams"), new ArrayList<>((Collection<?>) results.get(i).get()));
        }
    }

    /* Two clients in one flow */
    @Test
    void aModuleTwiceWithTwoResources() throws Exception
    {
        var flow = read("""
            steps:
              text:   { type: flow.input-string, config: { key: text } }
              once:   { type: words.greet, in: text }
              twice:  { type: others.greet, in: once }
              result: { type: flow.collect, in: twice, config: { name: result } }
            """);

        var nodes = TYPES.check(flow).build(WORDS.with(new Greeter("hi")), new Words(name("others")).with(new Greeter("oh")));
        assertEquals("oh hi Ada", Flow.createPipeline(nodes).run(Input.of("text", "Ada")).get("result"));

        var missing = assertThrows(InvalidFlow.class, () -> TYPES.check(flow).build(WORDS.with(new Greeter("hi"))));
        assertEquals(List.of(Problem.of("twice", "the module others isn't given its Greeter")), missing.problems());
        assertThrows(IllegalArgumentException.class, () -> TYPES.check(flow).build(new Words(name("unknown")).with(new Greeter("hi"))));
        assertThrows(IllegalArgumentException.class, () -> TYPES.check(flow).build(WORDS.with(new Greeter("hi")), WORDS.with(new Greeter("oh"))));
    }

    /* A resource isn't needed to find them, and one doesn't hide the others */
    @Test
    void everythingThatIsWrongIsToldAtOnce() throws Exception
    {
        var flow = read("""
            steps:
              text:     { type: flow.input-string }
              unknown:  { type: words.nope, in: text }
              nothing:  { in: text }
              many:     { type: words.greet, in: [ok, ok] }
              loop:     { type: words.greet, in: pool }
              pool:     { type: words.greet, in: loop }
              nowhere:  { type: words.greet, in: zz }
              field:    { type: flow.input-string, config: { key: k, kee: 1 } }
              which:    { type: words.greet, in: sides }
              output:   { type: words.greet, in: sides.top }
              number:   { type: words.by-length, in: ok, config: { longest: a few, after: soon } }
              kind:     { type: words.length, in: count }
              count:    { type: flow.count, in: ok }
              parallel: { type: words.greet, in: ok, maxParallelism: 2 }
              several:  { type: words.by-length, in: ok, config: { longest: 3 }, nonFatal: true }
              a.b:      { type: words.greet, in: ok }
              alone:    { type: flow.wait-for, in: ok }
              ok:       { type: flow.input-string, config: { key: k } }
              sides:    { type: words.by-length, in: ok, config: { longest: 3 } }
            """);

        var told = TYPES.check(flow).problems();
        assertEquals(told, assertThrows(InvalidFlow.class, () -> TYPES.check(flow).build()).problems().subList(0, told.size()));
        assertEquals(List.of(
            "text key: is missing",
            "unknown: there is no type words.nope",
            "nothing: has no type",
            "many: words.greet takes [value], but got [ok, ok]",
            "nowhere: there is no step zz",
            "field kee: isn't one of the settings",
            "which: sides gives [left, right]: which one?",
            "output: sides gives [left, right], not sides.top",
            "number longest: takes a whole number, but got a few",
            "number after: takes a duration such as PT1M30S, but got soon",
            "kind: count gives Integer, but its input value takes String",
            "parallel: maxParallelism is for a stream, and words.greet doesn't start one",
            "several: nonFatal can't be used on words.by-length, which is of the kind slice",
            "a.b: a name is made of letters, digits, - and _",
            "alone: its input other isn't linked",
            "loop: follows itself",
            "pool: follows itself"
        ), told.stream().map(Problem::toString).toList());
    }

    /* Each is told with its place, for a form to show it there */
    @Test
    void settingsAreCheckedAtEveryDepth() throws Exception
    {
        assertEquals(List.of(
            "a words[1].word: is missing",
            "a words[2].times: takes 1 to 9, but got 10",
            "a words[3]: is empty",
            "a words[4]: takes settings of its own, but got hey",
            "a ends.x: takes one of UP, DOWN, but got LEFT",
            "b words: takes a list, but got {\"word\":\"x\"}",
            "c: too many words"
        ), TYPES.check(read("""
            steps:
              a: { type: words.repeat, config: { words: [{ word: a }, { times: 2 }, { word: b, times: 10 }, null, hey], ends: { x: LEFT, y: UP } } }
              b: { type: words.repeat, config: { words: { word: x } } }
              c: { type: words.repeat, config: { words: [{ word: a, times: 9 }, { word: b, times: 9 }] } }
              d: { type: words.repeat, config: { words: [{ word: a }] } }
            """)).problems().stream().map(Problem::toString).toList());
    }

    /* The same for all the settings, at any depth: none of these types knows of it */
    @Test
    void aSettingTakesWhatTheRunIsGiven() throws Exception
    {
        var types = new FlowTypes(List.of(WORDS, new Line(new AtomicInteger())));
        var flow = read("""
            steps:
              word:   { type: flow.input-string, config: { key: word, default: a } }
              times:  { type: flow.input-number, config: { key: times, example: 3 } }
              day:    { type: flow.input-date, config: { key: day, default: 2026-12-27 } }
              items:  { type: flow.input-list, config: { key: items, of: JSON, default: [1, b] } }
              text:   { type: flow.text, config: { text: "${ word }/${day}-${times}.csv, $${word}, {word}, $5, ${" } }
              words:  { type: words.repeat, config: { words: [{ word: "${word}", times: "${times}" }, { word: b }] } }
              list:   { type: flow.list, config: { items: "${items}" } }
              called: { type: line.call, with: { line.again: { times: "${times}" } } }
              a:      { type: flow.collect, in: text, config: { name: text } }
              b:      { type: flow.collect, in: words, config: { name: "words ${times}" } }
              c:      { type: flow.collect, in: list, config: { name: list } }
              d:      { type: flow.collect, in: called, config: { name: called } }
            """);
        assertEquals(List.of(), types.check(flow).problems());
        assertEquals("b", types.check(flow).results().get("words 3"));
        assertEquals(
            List.of(
                "word of word in [text text, words words[0].word]",
                "times of times in [text text, words words[0].times, called with.line.again.times, b name]",
                "day of day in [text text]", "items of items in [list items]"
            ),
            types.check(flow).inputs().stream().map(input -> input.key() + " of " + input.step() + " in " + takers(input)).toList()
        );

        /* What a value looks like doesn't matter, even with what follows it */
        var filled = types.check(flow).forRun(Map.of("word", "${day} $${x} $", "times", "4.0", "items", "[\"${word}\", 1.50]"));
        var given = filled.input();
        assertEquals(List.of(), filled.problems());
        var output = Flow.createPipeline(filled.build(WORDS.with(new Greeter("hi")))).run(given);
        assertEquals("${day} $${x} $/2026-12-27-4.csv, ${word}, {word}, $5, ${", output.get("text"));
        assertEquals("${day} $${x} $ ".repeat(4) + "b b", output.get("words 4"));
        assertEquals("[\"${word}\",1.50]", Formats.JSON.writeValueAsString(output.get("list")));
        assertEquals("answer 3", output.get("called"));

        var joined = read("""
            steps:
              word: { type: flow.input-string, config: { key: word, default: a } }
              text: { type: flow.text, config: { text: "${word}{word}" } }
              a:    { type: flow.collect, in: text, config: { name: text } }
            """);
        given = TYPES.check(joined).forRun(Map.of("word", "$")).input();
        assertEquals("${word}", Flow.createPipeline(TYPES.check(joined).forRun(Map.of("word", "$")).build(WORDS.with(new Greeter("hi")))).run(given).get("text"));
        /* One step by itself, without the input that it names */
        assertEquals(1, TYPES.check(joined).inside("text").nodes().size());
    }

    /* What a run is given is held to the limits of the setting, as if it was written there */
    /* It would run with the default or the example of the input instead, without a word */
    @Test
    void aFlowWhoseSettingsNameAnInputIsMadeForARun() throws Exception
    {
        var flow = TYPES.check(read("""
            steps:
              word: { type: flow.input-string, config: { key: word, example: sample } }
              text: { type: flow.text, config: { text: "a ${word}" } }
              kept: { type: flow.collect, in: text, config: { name: kept } }
            """));
        assertEquals(List.of(), flow.problems());
        assertThrows(IllegalStateException.class, flow::build);
        var run = flow.forRun(Map.of("word", "real"));
        assertEquals("a real", Flow.createPipeline(run.build()).run(run.input()).get("kept"));
    }

    @Test
    void whatIsWrongWithWhatASettingTakesIsTold() throws Exception
    {
        var flow = read("""
            steps:
              times: { type: flow.input-number, config: { key: times, default: 3 } }
              bare:  { type: flow.input-string, config: { key: bare } }
              items: { type: flow.input-list, config: { key: items, default: [a] } }
              other: { type: flow.input-string, config: { key: other, default: "${times}" } }
              a:     { type: words.repeat, config: { words: [{ word: a, times: "${time}" }, { word: "${time} ${time}" }] } }
              b:     { type: words.repeat, config: { words: [{ word: "${bare}" }] } }
              c:     { type: flow.text, config: { text: "in ${items}" } }
              d:     { type: words.repeat, config: { words: "${times}" } }
              e:     { type: flows.none, inside: { x: { config: { y: "${time}" } } } }
            """);
        assertEquals(List.of(
            "other default: has ${times}, and an input can't use the value of another",
            "a words[0].times: has ${time}, and there is no input or variable of that name. To write this text as it is, use $${time}",
            "a words[1].word: has ${time}, and there is no input or variable of that name. To write this text as it is, use $${time}",
            "c text: has ${items} in a text, and items is a list: it can only be the whole setting",
            "e inside.x.y: has ${time}, and there is no input or variable of that name. To write this text as it is, use $${time}",
            "d words: takes a list, but got 3",
            "e: there is no type flows.none"
        ), TYPES.check(flow).problems().stream().map(Problem::toString).toList());

        var limited = read("""
            steps:
              times: { type: flow.input-number, config: { key: times, default: 3 } }
              a:     { type: words.repeat, config: { words: [{ word: a, times: "${times}" }] } }
            """);
        assertEquals(List.of(), TYPES.check(limited).problems());
        var filled = TYPES.check(limited).forRun(Map.of("times", "10"));
        assertEquals(List.of("a words[0].times: takes 1 to 9, but got 10"), problems(() -> filled.build(WORDS.with(new Greeter("hi")))));
    }

    /* Each use of a flow has its own values, which are known before the run unless they are linked */
    @Test
    void theSettingsOfAFlowThatIsAStepTakeWhatTheStepGives() throws Exception
    {
        var types = TYPES.with(Map.of("repeated", read("""
            steps:
              times:  { type: flow.input-number, config: { key: times, default: 2 } }
              word:   { type: flow.input-string, config: { key: word, example: x } }
              words:  { type: words.repeat, config: { words: [{ word: "${word}", times: "${times}" }] } }
              result: { type: flow.collect, in: words, config: { name: result } }
            """)));
        var flow = read("""
            steps:
              many: { type: flow.input-number, config: { key: many, default: 1 } }
              one:  { type: flows.repeated, config: { word: "${many}$${many}", times: "${many}" } }
              two:  { type: flows.repeated, config: { word: b } }
              more: { type: flows.repeated, config: { word: c }, inside: { words: { config: { words: [{ word: "d${many}" }] } } } }
              a:    { type: flow.collect, in: one, config: { name: one } }
              b:    { type: flow.collect, in: two, config: { name: two } }
              c:    { type: flow.collect, in: more, config: { name: more } }
            """);
        assertEquals(List.of(), types.check(flow).problems());
        /* A setting that is an input of the flow is told as one */
        assertEquals(List.of("one word -> word", "one times -> times", "more inside.words.words[0].word"), takers(types.check(flow).inputs().getFirst()));
        var inside = types.check(flow).inside("two");
        assertEquals(Map.of("times", "in0", "word", "in1"), inside.inputs());
        assertEquals(List.of("in1", "in0"), inside.nodes().getFirst().settings());
        /* With what the step changes, while the rest is told as it is there */
        var changed = types.check(flow).inside("more").nodes().getFirst();
        assertEquals(List.of(), changed.settings());
        assertEquals(inside.nodes().getFirst().step(), changed.step());
        var given = types.check(flow).forRun(Map.of("many", "3")).input();
        var output = Flow.createPipeline(types.check(flow).forRun(Map.of("many", "3")).build(WORDS.with(new Greeter("hi")))).run(given);
        assertEquals(List.of("3${many} 3${many} 3${many}", "b b", "d3 d3"), Stream.of("one", "two", "more").map(output::get).toList());

        assertEquals(List.of("linked: its flow has a problem: words words[0].word: has ${word}, and it is linked to text, whose value is only known during the run, and settings are read before it. Link it to an input, or write it in the step"), types.check(read("""
            steps:
              text:   { type: flow.text, config: { text: a } }
              linked: { type: flows.repeated, in: ["", text] }
            """)).problems().stream().map(Problem::toString).toList());
    }

    /* An input with neither a default nor an example: nothing is wrong, and nothing can be made before the run gives it */
    @Test
    void aSettingWaitsForWhatOnlyTheRunGives() throws Exception
    {
        var types = TYPES.with(Map.of("repeated", read("""
            steps:
              times:  { type: flow.input-number, config: { key: times } }
              word:   { type: flow.input-string, config: { key: word } }
              words:  { type: words.repeat, config: { words: [{ word: "<${word}>", times: "${times}" }] } }
              again:  { type: words.greet, in: words }
              result: { type: flow.collect, in: again, config: { name: result } }
            """)));
        var flow = read("""
            steps:
              result: { type: flow.collect, in: words, config: { name: words } }
              words:  { type: words.repeat, config: { words: [{ word: "a ${word}", times: "${many}" }], ends: { x: UP } } }
              many:   { type: flow.input-number, config: { key: many } }
              word:   { type: flow.input-string, config: { key: word } }
              used:   { type: flows.repeated, config: { word: "${word}", times: "${many}" } }
              linked: { type: flows.repeated, in: [many, word.value] }
              a:      { type: flow.collect, in: used, config: { name: used } }
              b:      { type: flow.collect, in: linked, config: { name: linked } }
            """);
        assertEquals(List.of(), types.check(flow).problems());
        assertEquals(List.of("words words[0].times", "used times -> times"), takers(types.check(flow).inputs().getFirst()));
        assertEquals("words words[0].times: has ${many}, whose value is only known when the flow runs", problems(() -> types.check(flow).build(WORDS.with(new Greeter("hi")))).get(1));
        assertEquals(2, problems(() -> types.check(flow).inside("words")).size());

        /* All of its steps are there, with their links */
        var inside = types.check(flow).inside("linked");
        assertEquals(
            List.of("words after [] with [in1, in0]", "again after [n0] with []"),
            inside.nodes().stream().map(node -> node.label().orElseThrow() + " after " + node.from() + " with " + node.settings()).toList()
        );
        assertEquals(Map.of("result", "n1"), inside.outputs());

        /* An input of the flow that changes it, which isn't the one inside with the same key */
        var changed = read("""
            steps:
              word: { type: flow.input-string, config: { key: word } }
              used: { type: flows.repeated, config: { word: a, times: 2 }, inside: { words: { config: { words: [{ word: "${word}" }] } } } }
            """);
        assertEquals(List.of(), types.check(changed).problems());
        assertEquals(List.of("used inside.words.words[0].word"), takers(types.check(changed).inputs().getFirst()));
        assertEquals(List.of(), types.check(changed).inside("used").nodes().getFirst().settings());

        var filled = types.check(flow).forRun(Map.of("many", "3", "word", "$${b}"));
        var given = filled.input();
        assertEquals(List.of(), filled.problems());
        var output = Flow.createPipeline(filled.build(WORDS.with(new Greeter("hi")))).run(given);
        assertEquals("a $${b} a $${b} a $${b}", output.get("words"));
        assertEquals(List.of("hi <$${b}> <$${b}> <$${b}>", "hi <$${b}> <$${b}> <$${b}>"), Stream.of("used", "linked").map(output::get).toList());

        /* What the settings are given is held to their limits, and what else is wrong is told before the run */
        assertEquals(
            List.of("words words[0].times", "used", "linked"),
            types.check(flow).forRun(Map.of("many", "10", "word", "b")).problems().stream().map(problem -> Stream.of(problem.step(), problem.setting()).flatMap(Optional::stream).collect(Collectors.joining(" "))).toList()
        );
        assertEquals(List.of("a words[0].time: isn't one of the settings", "b: its input word isn't linked, and has no value"), types.check(read("""
            steps:
              many: { type: flow.input-number, config: { key: many } }
              a:    { type: words.repeat, config: { words: [{ word: a, times: "${many}", time: 2 }] } }
              b:    { type: flows.repeated, in: many }
            """)).problems().stream().map(Problem::toString).toList());

        /* What the settings refuse together waits too: their names are the same text here, whatever a run gives */
        var pair = read("""
            steps:
              word: { type: flow.input-string, config: { key: word } }
              a:    { type: flow.pair, in: [word, word], config: { value: "${word}", other: "${word}" } }
            """);
        assertEquals(List.of(), TYPES.check(pair).problems());
        assertEquals(List.of("a: two values can't both be named b"), TYPES.check(pair).forRun(Map.of("word", "b")).problems().stream().map(Problem::toString).toList());
    }

    @Test
    void whatIsLeftOutHasItsDefault() throws Exception
    {
        var flow = read("""
            steps:
              words:  { type: words.repeat, config: { words: [{ word: a }, { word: b, times: 1 }] } }
              result: { type: flow.collect, in: words, config: { name: result } }
            """);

        assertEquals("a a b", Flow.createPipeline(TYPES.check(flow).build(WORDS.with(new Greeter("hi")))).run().get("result"));
        var settings = described(TYPES).filter(type -> type.type().equals("words.repeat")).findFirst().orElseThrow().settings();
        assertEquals(
            "{\"type\":\"object\",\"additionalProperties\":false,\"properties\":{\"word\":{\"type\":\"string\"},\"times\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":9,\"default\":2}},\"required\":[\"word\"]}",
            settings.at("/properties/words/items").toString()
        );
        assertThrows(IllegalArgumentException.class, () -> Schemas.of(WrongDefault.class));
    }

    /* Written from the last to the first, as a graph that is edited may be */
    @Test
    void aFlowMayBeAChainOfThousands()
    {
        var steps = new LinkedHashMap<String, FlowDefinition.Step>();
        for (int i = 20_000; i > 0; i--)
            steps.put("s" + i, new FlowDefinition.Step("words.greet", null, List.of("s" + (i - 1)), null, null, null, null, null, null));
        steps.put("s0", new FlowDefinition.Step("flow.input-string", null, null, Formats.JSON.createObjectNode().put("key", "k"), null, null, null, null, null));

        assertEquals(List.of(), TYPES.check(new FlowDefinition(Optional.empty(), null, steps)).problems());
    }

    /* What a file is like while someone writes it */
    @Test
    void aStepThatIsOnlyNamedHasNoType() throws Exception
    {
        assertEquals(
            List.of(Problem.of("a", "has no type"), Problem.of("b", "its input value isn't linked")),
            TYPES.check(read("""
                steps:
                  a:
                  b: { type: words.greet, in: [null] }
                """)).problems()
        );
    }

    @Test
    void aStepWrittenTwiceIsRefused()
    {
        assertThrows(InvalidFlow.class, () -> read("""
            steps:
              a: { type: flow.input-string, config: { key: k } }
              a: { type: flow.input-string, config: { key: other } }
            """));
    }

    /* What only noleme-flow can refuse is told by step too */
    @Test
    void whatTheActorsRefuseIsTold() throws Exception
    {
        var flow = read(GREETING.replace("maxParallelism: 4", "maxParallelism: 0"));

        assertEquals(List.of(), TYPES.check(flow).problems());
        var refused = assertThrows(InvalidFlow.class, () -> TYPES.check(flow).build(WORDS.with(new Greeter("hi"))));
        assertEquals(List.of(Optional.of("split")), refused.problems().stream().map(Problem::step).toList());
    }

    @Test
    void anErrorTellsItsStep() throws Exception
    {
        var nodes = TYPES.check(read(GREETING)).build(WORDS.with(new Greeter(null)));
        var error = assertThrows(RunException.class, () -> Flow.createPipeline(nodes).run(Input.of("text", "a world")));

        assertEquals(Optional.of("shout"), StepPath.stepOf(error.getMessage()));
    }

    /* Texts that YAML could take for something else have to come back as they were */
    @Test
    void aDefinitionIsTheSameOnceWrittenAndRead() throws Exception
    {
        for (String text : List.of("0123", "12", "1e3", "yes", "no", "null", "~", "", " a ", "2026-12-25", "12:30", "- a", "a: b", "{}", "#a", "'", "\"", "é\n\tb", "*.gz", "@a", "%a", "0x1F", "1_000", ".inf"))
        {
            var step = new FlowDefinition.Step("words.split", Optional.of("store"), List.of("text"), Formats.JSON.createObjectNode().put("separator", text), Optional.of(4), Optional.of(true), Map.of("words.twice", Formats.JSON.createObjectNode()), Map.of(
                "deep", new FlowDefinition.Change(Optional.of("store"), null, Optional.of(2), Optional.of(false), Optional.of(Map.of()), Map.of("deeper", new FlowDefinition.Change(null, Formats.JSON.createObjectNode().putNull("separator"), null, null, null, null)))
            ), branches(text));
            var flow = new FlowDefinition(Optional.of(text), Map.of("store", new FlowDefinition.Connection("shelf", null)), Map.of("split", step, "text", new FlowDefinition.Step("flow.input-string", null, null, null, null, null, null, null, null)));

            assertEquals(flow, Formats.JSON.readValue(Formats.JSON.writeValueAsString(flow), FlowDefinition.class));
            assertEquals(flow, FlowDefinition.ofYaml(flow.toYaml()), flow.toYaml());
        }
    }

    @Test
    void aTypeIsDescribed()
    {
        var described = Formats.JSON.<JsonNode>valueToTree(described(TYPES).filter(type -> type.type().equals("words.by-length")).findFirst().orElseThrow());

        assertEquals("""
            {"type":"words.by-length","description":"Tells the long words from the others","kind":"slice",\
            "inputs":[{"name":"value","type":"java.lang.String","accepts":["java.lang.String","java.lang.Object"],"isSetting":false}],\
            "outputs":[{"name":"left","type":"java.lang.String"},{"name":"right","type":"java.lang.String"}],\
            "settings":{"type":"object","additionalProperties":false,"properties":{"longest":{"type":"integer","description":"Of the short ones"},"after":{"type":"string","format":"duration"}},"required":["longest"]},"options":[],"connection":null}\
            """, described.toString());
    }

    /* Of the step alone: it isn't linked to anything here */
    @Test
    void theNodesOfASliceAreTold() throws Exception
    {
        var flow = read("""
            steps:
              sides: { type: words.by-length, in: not-there, config: { longest: 3 } }
              wrong: { type: words.by-length }
            """);
        var inside = TYPES.check(flow).inside("sides", WORDS.with(new Greeter("hi")));

        assertEquals(Map.of("value", "in0"), inside.inputs());
        assertEquals(List.of(Kind.PIPE, Kind.PIPE, Kind.PIPE, Kind.PIPE), inside.nodes().stream().map(Inside.Inner::kind).toList());
        assertEquals(2, inside.nodes().stream().filter(node -> node.from().equals(List.of("in0"))).count());
        for (String output : List.of("left", "right"))
        {
            var last = inside.nodes().stream().filter(node -> node.id().equals(inside.outputs().get(output))).findFirst().orElseThrow();
            assertTrue(last.at().orElseThrow().startsWith("FlowTypesTest.java:"));
            assertFalse(last.from().contains("in0"));
        }
        assertThrows(InvalidFlow.class, () -> TYPES.check(flow).inside("wrong", WORDS.with(new Greeter("hi"))));
        assertThrows(InvalidFlow.class, () -> TYPES.check(flow).inside("nowhere"));
    }

    @Test
    void stepsUseTheConnectionsTheyName() throws Exception
    {
        var closed = new ArrayList<String>();
        var types = new FlowTypes(List.of(new Shelves(name("shelf"), closed)));
        var shared = connections("""
            store:  { type: shelf, config: { place: cellar } }
            backup: { type: shelf, config: { place: hidden by that of the flow } }
            unused: { type: shelf, config: { place: closed, key: { secret: NOT_THERE } } }
            """);
        var flow = read(CONNECTED).within(shared);
        assertEquals(List.of(), types.check(flow).problems());
        try (var open = types.check(flow).connect(key -> Optional.of("the key " + key))) {
            var output = Flow.createPipeline(types.check(flow).build(open.and())).run();
            assertEquals("hammer from cellar", output.get("found"));
            assertEquals("hammer from attic with the key ATTIC", output.get("copied"));
            assertEquals(List.of(), closed);
        }
        assertEquals(List.of("cellar", "attic"), closed);
        try (var open = types.check(flow.alone("found")).connect(_ -> Optional.empty())) {
            assertEquals(1, types.check(flow).inside("found", open.and()).nodes().size());
        }
    }

    @Test
    void aConnectionThatFailsIsNamed() throws Exception
    {
        var closed = new ArrayList<String>();
        var types = new FlowTypes(List.of(new Shelves(name("shelf"), closed)));
        var flow = read(CONNECTED).within(connections("store: { type: shelf, config: { place: stuck } }"));
        var open = types.check(flow).connect(_ -> Optional.of("key"));
        assertEquals("the connection store can't be closed: stuck", assertThrows(IllegalStateException.class, open::close).getMessage());
        assertEquals(List.of("attic"), closed);

        var both = types.check(read(CONNECTED.replace("place: attic", "place: stuck")).within(connections("store: { type: shelf, config: { place: stuck } }"))).connect(_ -> Optional.of("key"));
        var failure = assertThrows(IllegalStateException.class, both::close);
        assertEquals(
            Set.of("the connection store can't be closed: stuck", "the connection backup can't be closed: stuck"),
            Set.of(failure.getMessage(), failure.getSuppressed()[0].getMessage())
        );

        /* As a module does whose optional dependency isn't there: those that were opened before it are closed */
        var missing = read(CONNECTED).within(connections("store: { type: shelf, config: { place: a missing library } }"));
        assertEquals(List.of("the connection store: a library that it needs is missing: a missing library"), problems(() -> types.check(missing).connect(_ -> Optional.of("key"))));
        assertEquals(List.of("attic", "attic"), closed);
    }

    @Test
    void whatOnlyTheNodesTellIsAProblemToo() throws Exception
    {
        var types = new FlowTypes(List.of(WORDS, new Shelves(name("shelf"), new ArrayList<>())));
        var apart = types.check(read("""
            steps:
              text:  { type: flow.text, config: { text: a b } }
              one:   { type: words.split, in: text, config: { separator: " " } }
              other: { type: words.split, in: text, config: { separator: " " } }
              short: { type: words.is-short, in: other }
              both:  { type: flow.interrupt-if, in: [one, short] }
            """));
        assertEquals(List.of(), apart.problems());
        assertEquals(1, apart.problemsOfNodes(_ -> Optional.empty(), WORDS.with(new Greeter("hi"))).size());

        /* The connections are told of, even if a step waits for the run */
        var waiting = types.check(read("steps:\n  name: { type: flow.input-string, config: { key: name } }\n  at: { type: shelf.at, config: { name: \"${name}\" } }\n  found: { type: shelf.find, in: at }\n")
            .within(connections("store: { type: shelf, config: { place: cellar, key: { secret: NOT_THERE } } }")));
        assertEquals(List.of("the connection store: there is no secret NOT_THERE"), waiting.problemsOfNodes(_ -> Optional.empty()).stream().map(Problem::toString).toList());

        /* That it can't be closed says nothing of the flow */
        var stuck = types.check(read("steps:\n  at: { type: shelf.at, config: { name: saw } }\n  found: { type: shelf.find, in: at }\n").within(connections("store: { type: shelf, config: { place: stuck } }")));
        assertEquals(List.of(), stuck.problemsOfNodes(_ -> Optional.empty()));
    }

    /* The last one has a million steps, and is looked at twenty times */
    @Test
    void flowsThatUseEachOtherAreCheckedOnce() throws Exception
    {
        Map<String, FlowDefinition> flows = new HashMap<>();
        flows.put("f0", read("steps:\n  a: { type: flow.text, config: { text: a } }\n"));
        for (int level = 1; level <= 20; level++)
            flows.put("f" + level, read("steps:\n  a: { type: flows.f%1$d }\n  b: { type: flows.f%1$d }\n".formatted(level - 1)));
        var types = TYPES.with(flows);
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> assertEquals(List.of(), types.check(flows.get("f20")).problems()));
    }

    @Test
    void theOnlyConnectionOfATypeNeedsNoName() throws Exception
    {
        var closed = new ArrayList<String>();
        var shelves = new Shelves(name("shelf"), closed);
        var types = new FlowTypes(List.of(shelves));
        var flow = read("steps:\n  at: { type: shelf.at, config: { name: saw } }\n  found: { type: shelf.find, in: at }\n  x: { type: flow.collect, in: found, config: { name: x } }");
        var store = connections("store: { type: shelf, config: { place: cellar } }");
        try (var open = types.check(flow.within(store)).connect(_ -> Optional.empty())) {
            assertEquals("saw from cellar", Flow.createPipeline(types.check(flow.within(store)).build(open.and())).run().get("x"));
        }

        /* Without any, only the application can give it */
        assertEquals(List.of(), types.check(flow).problems());
        assertEquals(List.of("found: needs a connection of the type shelf, and there is none"), problems(() -> types.check(flow).build()));
        assertEquals("saw from here", Flow.createPipeline(types.check(flow).build(shelves.with(new Shelves.Shelf("here", Optional.empty(), closed)))).run().get("x"));
        assertEquals(List.of("found: the module shelf isn't given its Shelf for the connection store"), problems(() -> types.check(flow.within(store)).build()));
    }

    @Test
    void whatIsWrongWithConnectionsIsTold() throws Exception
    {
        var closed = new ArrayList<String>();
        var types = new FlowTypes(List.of(new Shelves(name("shelf"), closed), new Shelves(name("box"), closed)));
        var flow = read("""
            connections:
              store:  { type: shelf, config: { place: cellar } }
              locked: { type: shelf, config: { place: cellar, key: { secret: NOT_THERE } } }
              wrong:  { type: shelf, config: { key: hunter2 } }
              big:    { type: box, config: { place: cellar } }
              empty:
            steps:
              at:   { type: shelf.at, connection: store, config: { name: saw } }
              a:    { type: shelf.find, in: at }
              b:    { type: shelf.find, in: at, connection: nope }
              c:    { type: shelf.find, in: at, connection: big }
              d:    { type: shelf.find, in: at, connection: wrong }
              e:    { type: shelf.find, in: at, connection: locked }
              f:    { type: shelf.find, in: at, connection: store }
            """);
        assertEquals(List.of(
            Problem.of("at", "shelf.at takes no connection"),
            Problem.of("a", "there are several connections of the type shelf: [store, locked, wrong]. Which one?"),
            Problem.of("b", "there is no connection nope"),
            Problem.of("c", "the connection big is of the type box, and shelf.find takes one of the type shelf"),
            Problem.ofFlow("the connection wrong: place is missing"),
            Problem.ofFlow("the connection wrong: key takes the name of a secret, as in { secret: NAME }")
        ), types.check(flow).problems());
        assertEquals(List.of(Problem.ofFlow("has no type")), types.check(flow.connections().get("empty")));

        /* None is left open when one can't be */
        assertEquals(List.of(
            "the connection wrong: place is missing",
            "the connection wrong: key takes the name of a secret, as in { secret: NAME }",
            "the connection locked: there is no secret NOT_THERE"
        ), problems(() -> types.check(flow).connect(_ -> Optional.empty())));
        assertEquals(List.of("cellar"), closed);
    }

    @Test
    void aConnectionIsDescribed()
    {
        var types = new FlowTypes(List.of(WORDS, new Shelves(name("shelf"), List.of())));
        var module = types.describe().getLast();
        assertEquals("shelf", module.connection().orElseThrow().type());
        assertEquals("[\"place\"]", module.connection().orElseThrow().settings().get("required").toString());
        assertEquals(List.of("shelf.find"), described(types).filter(type -> type.connection().equals(Optional.of("shelf"))).map(TypeDescription::type).toList());
    }

    @Test
    void aModuleIsDescribed()
    {
        var modules = new FlowTypes(List.of(WORDS)).describe();
        assertEquals(List.of("flow", "words"), modules.stream().map(ModuleDescription::name).toList());
        assertTrue(Formats.JSON.<JsonNode>valueToTree(modules.getFirst()).get("pictogram").stringValue().startsWith("M"));
        assertEquals(Optional.empty(), modules.getLast().pictogram());
        assertEquals(List.of("nonFatal", "with", "onError"), described(TYPES).filter(type -> type.type().equals("flow.interrupt-if")).findFirst().orElseThrow().options());
        assertThrows(IllegalArgumentException.class, () -> new Pictogram("M0 0\"/><script>"));
    }

    @Test
    void settingsThatArentDataAreRefusedAtTheStart()
    {
        var refused = assertThrows(IllegalArgumentException.class, () -> new FlowTypes(List.of(new Holding(Holding.Client.class))));
        assertEquals("Client.http: java.net.http.HttpClient isn't data that a file can hold", refused.getMessage());
        assertTrue(assertThrows(IllegalArgumentException.class, () -> new FlowTypes(List.of(new Holding(Holding.Wait.class)))).getMessage().endsWith("only a number has limits"));
        assertThrows(IllegalArgumentException.class, () -> new FlowTypes(List.of(WORDS, WORDS)));
    }

    /* As in the file, and not as in Java */
    @Test
    void aChoiceMayHaveAnotherNameThanInJava() throws Exception
    {
        var types = new FlowTypes(List.of(new Holding(Holding.Dyed.class)));
        assertEquals("[\"light-blue\",\"RED\"]", described(types).filter(type -> type.type().equals("holding.x")).findFirst().orElseThrow().settings().at("/properties/color/enum").toString());
        assertEquals(List.of("a color: takes one of light-blue, RED, but got LIGHT_BLUE"), types.check(read("""
            steps:
              text: { type: flow.text, config: { text: hello } }
              a:    { type: holding.x, in: text, config: { color: LIGHT_BLUE } }
              b:    { type: holding.x, in: text, config: { color: light-blue } }
            """)).problems().stream().map(Problem::toString).toList());
    }

    /* Short words go one way and the others another one, where the greeter fails for "world" */
    @Test
    void valuesAreStoppedReplacedAndLost() throws Exception
    {
        var flow = read("""
            steps:
              text:    { type: flow.input-string, config: { key: text } }
              split:   { type: words.split, in: text, config: { separator: " " } }
              short:   { type: words.is-short, in: split }
              long:    { type: flow.interrupt-if, in: [split, short] }
              little:  { type: flow.interrupt-if, in: [split, short], config: { when: false } }
              greeted: { type: words.greet, in: long, nonFatal: true }
              either:  { type: flow.or, in: [greeted, little] }
              each:    { type: flow.or-else, in: either, config: { value: nobody } }
              all:     { type: flow.all, in: each }
              result:  { type: flow.collect, in: all, config: { name: result } }
            """);
        assertEquals(List.of(), TYPES.check(flow).problems());

        var failed = new ArrayList<String>();
        var picky = WORDS.with(new Greeter("hello", "world"));
        Watcher told = (step, letter) -> failed.add(step + " " + letter.value() + " " + letter.cause().getMessage());
        var output = Flow.createPipeline(TYPES.check(flow).build(picky, FlowTypes.FLOW.with(told))).run(Input.of("text", "a whole world of streams"));

        assertEquals(List.of("a", "hello whole", "nobody", "of", "hello streams"), new ArrayList<>((Collection<?>) output.get("result")));
        assertEquals(List.of("greeted world not world"), failed);
        /* When the application asks for nothing, the log tells */
        var log = new ByteArrayOutputStream();
        var console = System.err;
        System.setErr(new PrintStream(log, true, StandardCharsets.UTF_8));
        try {
            assertEquals(5, ((Collection<?>) Flow.createParallel(Concurrency.of(4), TYPES.check(flow).build(picky)).run(Input.of("text", "a whole world of streams")).get("result")).size());
        }
        finally {
            System.setErr(console);
        }
        assertTrue(log.toString(StandardCharsets.UTF_8).contains("The step greeted failed"), log.toString(StandardCharsets.UTF_8));
        /* Without it, the same run fails */
        var fatal = read(flow.toYaml().replace("nonFatal: true", "nonFatal: false"));
        assertThrows(RunException.class, () -> Flow.createPipeline(TYPES.check(fatal).build(picky)).run(Input.of("text", "a whole world of streams")));
    }

    /* The greeter fails for "world" and "streams", and the first branch that matches takes a failure */
    @Test
    void whatAStepFailsForGoesToItsBranches() throws Exception
    {
        var flow = read("""
            steps:
              text:    { type: flow.input-string, config: { key: text } }
              split:   { type: words.split, in: text, config: { separator: " " } }
              short:   { type: words.is-short, in: split }
              greeted:
                type: words.greet
                in: split
                nonFatal: true
                onError:
                  worlds: { matching: "not wor[lk]d" }
                  little: { if: short }
              why:     { type: flow.pair, in: [split, greeted.worlds] }
              told:    { type: flow.or-else, in: why, config: { value: nobody } }
              either:  { type: flow.or, in: [greeted, told] }
              all:     { type: flow.all, in: either }
              result:  { type: flow.collect, in: all, config: { name: result } }
              tiny:    { type: flow.wait-for, in: [split, greeted.little] }
              short-ones: { type: flow.collect-all, in: tiny, config: { name: short } }
            """);
        assertEquals(List.of(), TYPES.check(flow).problems());
        var failed = new ArrayList<String>();
        Watcher told = (_, letter) -> failed.add(letter.value().toString());
        for (boolean isParallel : List.of(false, true))
        {
            failed.clear();
            for (var one : Map.of("world", "[hello a, {value=world, other=Failed[error=java.lang.IllegalArgumentException: not world, value=world]}, hello streams] []", "a", "[hello world, hello streams] [a]", "streams", "[hello a, hello world] []").entrySet())
            {
                var nodes = TYPES.check(flow).build(WORDS.with(new Greeter("hello", one.getKey())), FlowTypes.FLOW.with(told));
                var output = (isParallel ? Flow.createParallel(Concurrency.of(4), nodes) : Flow.createPipeline(nodes)).run(Input.of("text", "a world streams"));
                assertEquals(one.getValue(), output.get("result") + " " + output.get("short"));
            }
            assertEquals(List.of("streams"), failed);
        }
        /* Which none of them takes */
        var fatal = read(flow.toYaml().replace("nonFatal: true", "nonFatal: false"));
        assertThrows(RunException.class, () -> Flow.createPipeline(TYPES.check(fatal).build(WORDS.with(new Greeter("hello", "streams")))).run(Input.of("text", "a world streams")));
    }

    @Test
    void aBranchTakesATypeWhateverWrapsIt() throws Exception
    {
        var refused = new ConnectException("no server");
        for (var type : List.of("ConnectException", "java.net.ConnectException", "IOException"))
            assertTrue(Failed.ofType(type).transform(refused), type);
        /* The text of this one doesn't tell what it comes from */
        var wrapped = new IllegalStateException("no server", refused);
        assertTrue(Failed.ofType("IOException").transform(wrapped));
        assertFalse(Failed.matching("ConnectException").transform(wrapped));
        for (var type : List.of("Connect", "net.ConnectException", "connectexception", "SQLException"))
            assertFalse(Failed.ofType(type).transform(wrapped), type);

        var flow = read("""
            steps:
              text:    { type: flow.input-string, config: { key: text } }
              split:   { type: words.split, in: text, config: { separator: " " } }
              greeted: { type: words.greet, in: split, onError: { states: { type: IllegalStateException }, refused: { type: RuntimeException } } }
              result:  { type: flow.collect-all, in: greeted.refused, config: { name: result } }
              none:    { type: flow.collect-all, in: greeted.states, config: { name: none } }
            """);
        var output = Flow.createPipeline(TYPES.check(flow).build(WORDS.with(new Greeter("hello", "world")))).run(Input.of("text", "a world"));
        assertEquals("[Failed[error=java.lang.IllegalArgumentException: not world, value=world]] []", output.get("result") + " " + output.get("none"));
    }

    @Test
    void whatABranchGivesCanBeWritten()
    {
        var failure = new IllegalStateException("no pool", new IllegalArgumentException("no server"));
        assertEquals(new Failed("java.lang.IllegalStateException: no pool, because of java.lang.IllegalArgumentException: no server", "a"), Failed.of(new DeadLetter<>("a", failure)));
        /* What was read can't be again */
        assertNull(Failed.of(new DeadLetter<>(new ByteArrayInputStream(new byte[1]), failure)).value());
        /* A record that can't be read, whose bytes would be in base64 in JSON */
        assertEquals("{\"né", Failed.of(new DeadLetter<>("{\"né".getBytes(StandardCharsets.UTF_8), failure)).value());
        assertArrayEquals(new byte[] { -1, 1 }, (byte[]) Failed.of(new DeadLetter<>(new byte[] { -1, 1 }, failure)).value());
        assertNull(Failed.of(new DeadLetter<>(null, failure)).value());
    }

    @Test
    void whatIsWrongWithABranchIsTold() throws Exception
    {
        assertEquals(List.of(
            "one onError.a b: a name is made of letters, digits, - and _",
            "one onError.value: is already what words.greet gives. It needs another name",
            "one onError.value: never takes anything: a b, which comes before it, takes all the failures",
            "one onError.value.matching: isn't a regular expression: Unclosed group",
            "one onError.both: never takes anything: a b, which comes before it, takes all the failures",
            "one onError.both: takes only one of type, matching and if",
            "one onError.both.type: isn't the name of an exception, such as ConnectException",
            "one onError.both.matching: has no text to find",
            "one onError.both.if: isn't linked",
            "one onError.both: isn't followed by any step, so its failures would be lost. To only have them in the log, use nonFatal",
            "two: length gives Integer, but its input onError.other.if takes Boolean",
            "two: there is no step nowhere",
            "all: onError can't be used on flow.all, which is of the kind accumulate",
            "three: one.a b gives Failed, but its input value takes String",
            "four: one gives [value], not one.nothing"
        ), problems(() -> TYPES.check(read("""
            steps:
              text:   { type: flow.text, config: { text: a } }
              length: { type: words.length, in: text }
              one:    { type: words.greet, in: text, onError: { a b: , value: { matching: "(" }, both: { type: "IOException|SQLException", matching: "", if: "" } } }
              two:    { type: words.greet, in: text, onError: { other: { if: length }, no: { if: nowhere } } }
              all:    { type: flow.all, in: text, onError: { failed: } }
              three:  { type: words.greet, in: one.a b }
              four:   { type: words.greet, in: one.nothing }
              r1:     { type: flow.collect, in: one.value, config: { name: r1 } }
              r2:     { type: flow.collect, in: two.other, config: { name: r2 } }
              r3:     { type: flow.collect, in: two.no, config: { name: r3 } }
              r4:     { type: flow.collect, in: all.failed, config: { name: r4 } }
            """)).build(WORDS.with(new Greeter("hi")))));
        /* What it depends on comes before it, as what it is given does */
        assertEquals(List.of("one: follows itself", "two: follows itself"), problems(() -> TYPES.check(read("""
            steps:
              one: { type: words.greet, in: text, onError: { failed: { if: two } } }
              two: { type: words.is-short, in: one }
              text: { type: flow.text, config: { text: a } }
              r1:  { type: flow.collect, in: one.failed, config: { name: r1 } }
            """)).build(WORDS.with(new Greeter("hi")))));
        assertTrue(problems(() -> TYPES.with(Map.of("greet", read("steps: { text: { type: flow.text, config: { text: a } }, r1: { type: flow.collect, in: text, config: { name: text } } }"))).check(read("""
            steps:
              greeted: { type: flows.greet, onError: { failed: } }
              r1:      { type: flow.collect, in: greeted.failed, config: { name: r1 } }
            """)).build()).contains("greeted: onError can't be used on flows.greet, which is a flow"));
    }

    /* The second stream is asked for each word of the first, and only the first one is held back, then stopped */
    @Test
    void aStreamGoesAtThePaceThatSomeoneWants() throws Exception
    {
        var types = TYPES.with(Map.of("letters", read("""
            steps:
              word:   { type: flow.input-string, config: { key: word } }
              split:  { type: words.split, in: word, config: { separator: "" } }
              all:    { type: flow.all, in: split }
              result: { type: flow.collect, in: all, config: { name: letters } }
            """)));
        var flow = read("""
            steps:
              text:    { type: flow.input-string, config: { key: text } }
              split:   { type: words.split, in: text, config: { separator: " " } }
              spelled: { type: flows.letters, in: split }
              all:     { type: flow.all, in: spelled }
              result:  { type: flow.collect, in: all, config: { name: result } }
            """);
        assertEquals(List.of("split", "spelled/split"), types.check(flow).streams());

        var paces = new ArrayDeque<>(List.of(Pace.GO_ON, Pace.WAIT, Pace.WAIT, Pace.GO_ON, Pace.STOP));
        var asked = new HashSet<String>();
        var told = new Watcher()
        {
            @Override
            public void failed(String step, DeadLetter<?> letter) {}

            @Override
            public synchronized Pace paceOf(String step)
            {
                asked.add(step);
                return step.equals("split") ? paces.removeFirst() : Pace.GO_ON;
            }
        };
        long start = System.nanoTime();
        var output = Flow.createParallel(Concurrency.of(4), types.check(flow).build(WORDS.with(new Greeter("hi")), FlowTypes.FLOW.with(told))).run(Input.of("text", "ab cd ef gh"));
        assertEquals(List.of(List.of("a", "b"), List.of("c", "d")), output.get("result"));
        assertEquals(List.of(), List.copyOf(paces));
        assertEquals(Set.of("split", "spelled/split"), asked);
        assertTrue(System.nanoTime() - start > 200_000_000, "It didn't wait");
    }

    /* It answers at the third call */
    @Test
    void aStepIsCalledThroughWhatItAsksFor() throws Exception
    {
        assertEquals("answer 3", answer("{ line.again: { times: 3 } }", new Line(new AtomicInteger())));
        /* Whatever their order in the file, the last one that the module declares goes around the other */
        var calls = new AtomicInteger();
        assertEquals("nobody", answer("{ line.instead: { word: nobody }, line.again: }", new Line(calls)));
        assertEquals(2, calls.get());
        assertThrows(RunException.class, () -> answer("{ line.again: }", new Line(new AtomicInteger())));

        assertEquals(List.of(
            "one with.line.again.times: takes 1 or more, but got 0",
            "one with.line.instead.word: is missing",
            "two with.line.nope: isn't one of [line.again, line.instead]",
            "all: with can't be used on flow.all, which is of the kind accumulate"
        ), new FlowTypes(List.of(new Line(new AtomicInteger()))).check(read("""
            steps:
              one: { type: line.call, with: { line.again: { times: 0 }, line.instead: } }
              two: { type: line.call, with: { line.nope: {} } }
              all: { type: flow.all, in: one, with: { line.again: {} } }
            """)).problems().stream().map(Problem::toString).toList());

        var described = new FlowTypes(List.of(new Line(new AtomicInteger()))).describe().getLast();
        assertEquals(List.of("line.again", "line.instead"), described.wrappers().stream().map(WrapperDescription::wrapper).toList());
        assertEquals(List.of("nonFatal", "with", "onError"), described.types().getFirst().options());
    }

    private static Object answer(String with, Line line) throws Exception
    {
        return Flow.createPipeline(new FlowTypes(List.of(line)).check(read("""
            steps:
              call:   { type: line.call, with: %s }
              result: { type: flow.collect, in: call, config: { name: result } }
            """.formatted(with))).build()).run().get("result");
    }

    /* As YAML has it: a number stays one */
    @Test
    void whatIsWrittenIsWhatGoesOn() throws Exception
    {
        for (var written : Map.of("3", 3, "a text", "a text", "[a, 1]", List.of("a", 1), "{ a: true }", Map.of("a", true)).entrySet())
        {
            var flow = read("""
                steps:
                  text:    { type: flow.input-string, config: { key: text } }
                  yes:     { type: words.is-short, in: text }
                  stopped: { type: flow.interrupt-if, in: [text, yes] }
                  else:    { type: flow.or-else, in: stopped, config: { value: %s } }
                  result:  { type: flow.collect, in: else, config: { name: result } }
                """.formatted(written.getKey()));
            assertEquals(written.getValue(), Flow.createPipeline(TYPES.check(flow).build(WORDS.with(new Greeter("hi")))).run(Input.of("text", "a")).get("result"));
        }
    }

    @Test
    void aFlowTellsWhatItsRunsNeedAndGive() throws Exception
    {
        var flow = read(INPUTS);

        assertEquals(List.of(), TYPES.check(flow).problems());
        assertEquals("""
            [{"key":"who","schema":{"type":"string","description":"Is greeted","examples":["ada"]},"step":"a","takenBy":[]},\
            {"key":"times","schema":{"type":"number","minimum":1,"maximum":9.5,"default":2},"step":"b","takenBy":[]},\
            {"key":"day","schema":{"type":"string","format":"date","default":"2026-12-25"},"step":"c","takenBy":[]},\
            {"key":"tone","schema":{"type":"string","enum":["loud","low"],"default":"low"},"step":"d","takenBy":[]}]\
            """, Formats.JSON.writeValueAsString(TYPES.check(flow).inputs()));
        assertEquals(List.of("greeted", "other"), List.copyOf(TYPES.check(flow).results().keySet()));
    }

    @Test
    void aTextOfSeveralLinesIsAskedForAsSuch() throws Exception
    {
        var flow = read("""
            steps:
              note:   { type: flow.input-text, config: { key: note, default: "one\\ntwo" } }
              result: { type: flow.collect, in: note, config: { name: result } }
            """);

        assertEquals("[{\"key\":\"note\",\"schema\":{\"type\":\"string\",\"format\":\"multiline\",\"default\":\"one\\ntwo\"},\"step\":\"note\",\"takenBy\":[]}]", Formats.JSON.writeValueAsString(TYPES.check(flow).inputs()));
        var given = TYPES.check(flow).forRun(Map.of("note", " a\n\nb\n")).input();
        assertEquals(" a\n\nb\n", Flow.createPipeline(TYPES.check(flow).build(WORDS.with(new Greeter("hi")))).run(given).get("result"));

        /* The step that asks for it has room for its default too */
        var asks = TYPES.describe().getFirst().types().stream().filter(type -> type.type().equals("flow.input-text")).findFirst().orElseThrow();
        assertEquals("multiline", asks.settings().at("/properties/default/format").asString());
    }

    @Test
    void aTextIsCutIntoAList() throws Exception
    {
        var flow = read("""
            steps:
              text:   { type: flow.input-text, config: { key: text } }
              commas: { type: flow.split, in: text }
              bars:   { type: flow.split, in: text, config: { separator: "|" } }
              each:   { type: flow.each, in: commas }
              a:      { type: flow.collect-all, in: each, config: { name: commas } }
              b:      { type: flow.collect, in: bars, config: { name: bars } }
            """);
        var output = Flow.createPipeline(TYPES.check(flow).build(WORDS.with(new Greeter("hi")))).run(Input.of("text", "35, 75,\r\n\n2A|974 ,"));
        assertEquals(List.of("35", "75", "2A|974"), List.copyOf((Collection<?>) output.get("commas")));
        assertEquals(List.of("35, 75,", "2A", "974 ,"), List.copyOf((Collection<?>) output.get("bars")));

        var problems = TYPES.check(read("steps: { text: { type: flow.text, config: { text: a } }, cut: { type: flow.split, in: text, config: { separator: '' } } }")).problems();
        assertEquals(1, problems.size());
        assertTrue(problems.getFirst().toString().contains("its separator is empty"), problems.toString());
    }

    /* From a form, an item per line. From an agent, or the flow that has this one as a step, JSON */
    @Test
    void aRunIsGivenAList() throws Exception
    {
        var flow = read("""
            steps:
              codes: { type: flow.input-list, config: { key: codes, default: [35, 2A], example: [75] } }
              more:  { type: flow.input-list, config: { key: more, of: JSON, default: [35, 2A] } }
              each:  { type: flow.each, in: codes }
              a:     { type: flow.collect-all, in: each, config: { name: codes } }
              b:     { type: flow.collect, in: more, config: { name: more } }
            """);
        assertEquals(List.of(), TYPES.check(flow).problems());
        assertEquals("""
            [{"key":"codes","schema":{"type":"array","items":{"type":"string"},"default":["35","2A"],"examples":[["75"]]},"step":"codes","takenBy":[]},\
            {"key":"more","schema":{"type":"array","items":{},"default":[35,"2A"]},"step":"more","takenBy":[]}]\
            """, Formats.JSON.writeValueAsString(TYPES.check(flow).inputs()));

        assertEquals("[\"01\",\"Paris, France\",\"[a\"]", given(flow, "codes", " 01\r\n\nParis, France \n[a"));
        assertEquals("[\"[a\",\"b\"]", given(flow, "codes", "[a\nb"));
        assertEquals("[\"1.50\",\"b\",\"{\\\"c\\\":1}\"]", given(flow, "codes", "[1.50, \"b\", {\"c\": 1}]"));
        assertEquals("[\"35\",\"2A\"]", given(flow, "codes", " "));
        assertEquals("[]", given(flow, "codes", "[]"));

        assertEquals("[1.50,\"b\",{\"c\":1},[2]]", given(flow, "more", "[1.50, \"b\", {\"c\": 1}, [2]]"));
        assertEquals("[{\"c\":1},{\"c\":2},3]", given(flow, "more", "{\"c\": 1}\n{\n\"c\": 2\n}\n3"));
        for (var wrong : List.of("2A", "[1", "[1] 2", "{\"c\": 1}\n{"))
            assertEquals(List.of("more: more takes values in JSON, as a list or one per line"), problems(() -> TYPES.check(flow).forRun(Map.of("more", wrong)).input()), wrong);
    }

    @Test
    void aRunIsToldYesOrNo() throws Exception
    {
        var flow = read("""
            steps:
              send:  { type: flow.input-boolean, config: { key: send, description: Whether to send it } }
              quiet: { type: flow.input-boolean, config: { key: quiet, default: true } }
              text:  { type: flow.text, config: { text: "send ${send}, quiet ${quiet}" } }
              kept:  { type: flow.interrupt-if, in: [text, send], config: { when: "${quiet}" } }
              else:  { type: flow.or-else, in: kept, config: { value: stopped } }
              r1:    { type: flow.collect, in: else, config: { name: kept } }
              r2:    { type: flow.collect, in: send, config: { name: send } }
            """);
        assertEquals(List.of(), TYPES.check(flow).problems());
        assertEquals("""
            [{"key":"send","schema":{"type":"boolean","description":"Whether to send it","default":false},"step":"send","takenBy":[{"step":"text","setting":"text","input":null}]},\
            {"key":"quiet","schema":{"type":"boolean","default":true},"step":"quiet","takenBy":[{"step":"text","setting":"text","input":null},{"step":"kept","setting":"when","input":null}]}]\
            """, Formats.JSON.writeValueAsString(TYPES.check(flow).inputs()));

        /* Nobody has to say no */
        assertEquals("\"send false, quiet true\"", given(flow, "send", "kept", " "));
        assertEquals("false", given(flow, "send", ""));
        assertEquals("true", given(flow, "send", " true "));
        assertEquals("\"stopped\"", given(flow, "send", "kept", "true"));
        assertEquals("\"stopped\"", given(flow, "quiet", "kept", "false"));
        assertEquals("true", TYPES.check(flow).inputs().getFirst().written(Formats.JSON.valueToTree(true)), "as a program sends it");
        assertEquals(List.of("send: send takes true or false, but got yes"), problems(() -> TYPES.check(flow).forRun(Map.of("send", "yes")).input()));

        var types = TYPES.with(Map.of("sent", flow));
        var user = types.check(read("steps: { used: { type: flows.sent, config: { send: true, quiet: false } }, r: { type: flow.collect, in: used.kept, config: { name: kept } } }"));
        assertEquals("send true, quiet false", Flow.createPipeline(user.build(WORDS.with(new Greeter("hi")))).run(user.input()).get("kept"));
        assertEquals(List.of("used send: takes true or false, but got maybe"),
            types.check(read("steps: { used: { type: flows.sent, config: { send: maybe } }, r: { type: flow.collect, in: used.kept, config: { name: kept } } }")).problems().stream().map(Problem::toString).toList());
    }

    /* What a program sends is of any type, and becomes what someone would type */
    @Test
    void aRunIsGivenAnyValueInJson() throws Exception
    {
        var flow = read("""
            steps:
              order: { type: flow.input-json, config: { key: order, default: { id: 1, tags: [a] }, example: [2, b] } }
              name:  { type: flow.input-string, config: { key: name, default: "" } }
              tags:  { type: flow.input-list, config: { key: tags, default: [] } }
              fixed: { type: flow.list, config: { items: ["${order}"] } }
              a:     { type: flow.collect, in: order, config: { name: order } }
              b:     { type: flow.collect, in: fixed, config: { name: fixed } }
            """);
        assertEquals(List.of(), TYPES.check(flow).problems());
        assertEquals("""
            {"key":"order","schema":{"format":"json","default":{"id":1,"tags":["a"]},"examples":[[2,"b"]]},"step":"order","takenBy":[{"step":"fixed","setting":"items[0]","input":null}]}\
            """, Formats.JSON.writeValueAsString(TYPES.check(flow).inputs().getFirst()));

        assertEquals("{\"id\":1,\"tags\":[\"a\"]}", given(flow, "order", " "));
        for (var one : List.of("{\"id\":2.50}", "[1,{\"a\":null}]", "\"a text\"", "3", "true"))
            assertEquals(one, given(flow, "order", one));
        for (var wrong : List.of("a text", "{\"id\": ", "1 2", "null"))
            assertEquals(List.of("order: order takes a value in JSON, where a text is in double quotes"), problems(() -> TYPES.check(flow).forRun(Map.of("order", wrong))), wrong);
        assertEquals("[{\"id\":3}]", given(flow, "order", "fixed", "{\"id\": 3}"));

        var inputs = TYPES.check(flow).inputs();
        assertEquals("\"12\"", inputs.get(0).written(Formats.JSON.valueToTree("12")));
        assertEquals("12", inputs.get(1).written(Formats.JSON.valueToTree("12")));
        assertEquals("[\"a\",1]", inputs.get(2).written(Formats.JSON.valueToTree(List.of("a", 1))));

        var inText = read("steps: { order: { type: flow.input-json, config: { key: order, default: { id: 1 } } }, text: { type: flow.text, config: { text: 'a ${order}' } } }");
        assertEquals(List.of("text text: has ${order} in a text, and order is an object: it can only be the whole setting"), TYPES.check(inText).problems().stream().map(Problem::toString).toList());
    }

    /* A text that a step gives is a value, and not JSON to read */
    @Test
    void aFlowIsGivenAnyValueByAStep() throws Exception
    {
        var types = TYPES.with(Map.of("told", read("""
            steps:
              any: { type: flow.input-json, config: { key: any } }
              out: { type: flow.collect, in: any, config: { name: out } }
            """)));
        var flow = read("""
            steps:
              text:    { type: flow.text, config: { text: a text } }
              date:    { type: flow.date, config: { date: 2026-12-25 } }
              linked:  { type: flows.told, in: text }
              dated:   { type: flows.told, in: date }
              written: { type: flows.told, config: { any: { id: 1 } } }
              a:       { type: flow.collect, in: linked, config: { name: linked } }
              b:       { type: flow.collect, in: dated, config: { name: dated } }
              c:       { type: flow.collect, in: written, config: { name: written } }
            """);
        assertEquals(List.of(), types.check(flow).problems());
        var output = Flow.createPipeline(types.check(flow).build()).run();
        assertEquals("a text", output.get("linked"));
        assertEquals("2026-12-25", output.get("dated"));
        assertEquals("{\"id\":1}", output.get("written").toString());
    }

    private static String given(FlowDefinition flow, String key, String written) throws Exception
    {
        return given(flow, key, key, written);
    }

    private static String given(FlowDefinition flow, String key, String result, String written) throws Exception
    {
        var run = TYPES.check(flow).forRun(Map.of(key, written));
        return Formats.JSON.writeValueAsString(Flow.createPipeline(run.build(WORDS.with(new Greeter("hi")))).run(run.input()).get(result));
    }

    @Test
    void aFlowIsGivenAListByAStep() throws Exception
    {
        var types = TYPES.with(Map.of("listed", read("""
            steps:
              codes: { type: flow.input-list, config: { key: codes } }
              out:   { type: flow.collect, in: codes, config: { name: out } }
            """)));
        var flow = read("""
            steps:
              list:    { type: flow.list, config: { items: [35, 2A, "a, \\"b\\""] } }
              linked:  { type: flows.listed, in: list }
              written: { type: flows.listed, config: { codes: [35, 2A] } }
              a:       { type: flow.collect, in: linked, config: { name: linked } }
              b:       { type: flow.collect, in: written, config: { name: written } }
            """);
        assertEquals(List.of(), types.check(flow).problems());
        var output = Flow.createPipeline(types.check(flow).build(WORDS.with(new Greeter("hi")))).run();
        assertEquals(List.of("35", "2A", "a, \"b\""), output.get("linked"));
        assertEquals(List.of("35", "2A"), output.get("written"));
    }

    @Test
    void aValueIsWrittenInTheFlow() throws Exception
    {
        var flow = read("""
            steps:
              number: { type: flow.number, config: { number: 9.5 } }
              date:   { type: flow.date, config: { date: 2026-12-25 } }
              list:   { type: flow.list, config: { items: [35, 2A, { town: Rennes }] } }
              a:      { type: flow.collect, in: number, config: { name: number } }
              b:      { type: flow.collect, in: date, config: { name: date } }
              c:      { type: flow.collect, in: list, config: { name: list } }
            """);
        assertEquals(List.of(), TYPES.check(flow).problems());
        var output = Flow.createPipeline(TYPES.check(flow).build(WORDS.with(new Greeter("hi")))).run();
        assertEquals(new BigDecimal("9.5"), output.get("number"));
        assertEquals(LocalDate.of(2026, 12, 25), output.get("date"));
        assertEquals("[35,\"2A\",{\"town\":\"Rennes\"}]", Formats.JSON.writeValueAsString(output.get("list")));

        var wrong = read("steps: { a: { type: flow.number, config: { number: few } }, b: { type: flow.date, config: { date: soon } }, c: { type: flow.list, config: { items: 35 } } }");
        assertEquals(List.of("a number: takes a number, but got few", "b date: takes a date such as 2026-12-25, but got soon", "c items: takes a list, but got 35"), TYPES.check(wrong).problems().stream().map(Problem::toString).toList());
    }

    /* A form sends texts, and a step takes a number or a date */
    @Test
    void whatIsWrittenIsReadAsItsInputAsks() throws Exception
    {
        var flow = read(INPUTS);

        var given = TYPES.check(flow).forRun(Map.of("who", " ada ", "times", " 9.5 ", "day", "", "tone", "loud", "nobody", "asks")).input();
        assertEquals(List.of(" ada ", new BigDecimal("9.5"), LocalDate.of(2026, 12, 25), "loud"), Stream.of("who", "times", "day", "tone").map(given::get).toList());
        assertFalse(given.has("nobody"));
        assertEquals(new BigDecimal("9.5"), Flow.createPipeline(TYPES.check(flow).build(WORDS.with(new Greeter("hi")))).run(given).get("other"));

        assertEquals(List.of(
            "a: a run needs a value for who",
            "b: times takes a number from 1 to 9.5, but got 10",
            "c: day takes a date such as 2026-12-25, but got tomorrow",
            "d: tone takes one of loud, low, but got shy"
        ), problems(() -> TYPES.check(flow).forRun(Map.of("times", "10", "day", "tomorrow", "tone", "shy")).input()));
    }

    @Test
    void inputsThatDontHoldTogetherAreTold() throws Exception
    {
        var flow = read("""
            steps:
              a:     { type: flow.input-string, config: { key: who } }
              same:  { type: flow.input-string, config: { key: who } }
              other: { type: flow.input-date, config: { key: who } }
              range: { type: flow.input-number, config: { key: n, default: 3, max: 2 } }
              empty: { type: flow.input-choice, config: { key: c, choices: [] } }
              which: { type: flow.input-choice, config: { key: d, choices: [x], default: y } }
              typed: { type: flow.input-number, config: { key: e, default: a few } }
            """);

        assertEquals(List.of(
            "range: its default 3 is outside its limits",
            "empty: there is nothing to choose from",
            "which: its default y isn't one of its choices",
            "typed default: takes a number, but got a few",
            "other: asks for the input who, which a already asks for with other settings"
        ), TYPES.check(flow).problems().stream().map(Problem::toString).toList());
        assertEquals(List.of("who"), TYPES.check(flow).inputs().stream().map(RunInput::key).toList());
    }

    /* A run gives its results by name, and one would replace the other */
    @Test
    void twoResultsOfOneNameAreTold() throws Exception
    {
        var flow = read("""
            steps:
              who:   { type: flow.input-string, config: { key: who } }
              one:   { type: flow.collect, in: who, config: { name: out } }
              other: { type: flow.collect-all, in: who, config: { name: out } }
              apart: { type: flow.collect, in: who, config: { name: apart } }
            """);
        assertEquals(List.of("other name: is already used by the result one: a run would only keep one of them"), TYPES.check(flow).problems().stream().map(Problem::toString).toList());
    }

    @Test
    void aFlowIsAStepOfAnother() throws Exception
    {
        var types = TYPES.with(Map.of("greeting", read(GREETING)));
        var flow = read("""
            steps:
              given:  { type: flow.input-string, config: { key: sentence } }
              one:    { type: flows.greeting, in: given }
              two:    { type: flows.greeting, config: { text: some other words } }
              unused: { type: flows.greeting, config: { text: nobody looks } }
              first:  { type: flow.collect, in: one, config: { name: first } }
              second: { type: flow.collect, in: two.result, config: { name: second } }
            """);
        assertEquals(List.of(), types.check(flow).problems());
        assertEquals(List.of("sentence"), types.check(flow).inputs().stream().map(RunInput::key).toList());
        assertEquals(Map.of("first", "first", "second", "second"), types.check(flow).results());

        var ran = new ConcurrentHashMap<String, Integer>();
        FlowListener listener = event -> {
            if (event instanceof FlowEvent.StepRan step)
                step.step().name().flatMap(StepPath::outputOf).ifPresent(output -> ran.merge(StepPath.stepOf(step.step().label()).orElseThrow() + "." + output, 1, Integer::sum));
        };
        var output = Flow.createParallel(ParallelOptions.of(Concurrency.of(4)).withListener(listener), types.check(flow).build(WORDS.with(new Greeter("hi")))).run(Input.of("sentence", "a world of streams"));
        assertEquals(List.of("hi world", "hi streams"), List.copyOf((Collection<?>) output.get("first")));
        assertEquals(List.of("hi some", "hi other", "hi words"), List.copyOf((Collection<?>) output.get("second")));
        /* Not the nodes inside, and even for one whose outputs go nowhere */
        assertEquals(Map.of("one.result", 1, "two.result", 1, "unused.result", 1), ran.entrySet().stream().filter(entry -> !entry.getKey().startsWith("given")).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
    }

    @Test
    void aStreamIsOneResult() throws Exception
    {
        var types = TYPES.with(Map.of("words", read("""
            steps:
              text:  { type: flow.input-string, config: { key: text } }
              split: { type: words.split, in: text, config: { separator: " " } }
              kept:  { type: flow.collect-all, in: split, config: { name: words } }
            """)));
        var flow = read("""
            steps:
              used:   { type: flows.words, config: { text: a few words } }
              here:   { type: flow.collect, in: used, config: { name: gathered there } }
              each:   { type: flow.each, in: used.words }
              result: { type: flow.collect-all, in: each, config: { name: gathered here } }
            """);
        assertEquals(List.of(), types.check(flow).problems());
        assertEquals(Map.of("gathered there", "here", "gathered here", "result"), types.check(flow).results());
        var output = Flow.createPipeline(types.check(flow).build(WORDS.with(new Greeter("hi")))).run();
        assertEquals(List.of("a", "few", "words"), List.copyOf((Collection<?>) output.get("gathered there")));
        assertEquals(List.of("a", "few", "words"), List.copyOf((Collection<?>) output.get("gathered here")));

        var changed = read("steps: { used: { type: flows.words, config: { text: a }, inside: { kept: { config: { name: other } } } } }");
        assertEquals(List.of("used inside.kept: can't be changed: it is an input or a result of flows.words"), types.check(changed).problems().stream().map(Problem::toString).toList());
    }

    /* It runs for each of them */
    @Test
    void aFlowTakesTheItemsOfAStream() throws Exception
    {
        var types = TYPES.with(Map.of(
            "times", read("""
                steps:
                  n:    { type: flow.input-number, config: { key: n, max: 5 } }
                  kept: { type: flow.collect, in: n, config: { name: kept } }
                """),
            "deep", read("""
                steps:
                  text: { type: flow.input-string, config: { key: text } }
                  size: { type: words.length, in: text }
                  n:    { type: flows.times, in: size }
                  out:  { type: flow.collect, in: n.kept, config: { name: size } }
                """)
        ));
        var flow = read("""
            steps:
              text:   { type: flow.input-string, config: { key: text } }
              split:  { type: words.split, in: text, config: { separator: " " } }
              sizes:  { type: flows.deep, in: split }
              all:    { type: flow.all, in: sizes }
              result: { type: flow.collect, in: all, config: { name: result } }
            """);
        assertEquals(List.of(), types.check(flow).problems());
        var pipeline = Flow.createPipeline(types.check(flow).build(WORDS.with(new Greeter("hi"))));
        assertEquals(List.of(new BigDecimal(1), new BigDecimal(3)), List.copyOf((Collection<?>) pipeline.run(Input.of("text", "a few")).get("result")));

        /* As typed by someone, what comes from another step stays within the limits of the input */
        var refused = assertThrows(RunException.class, () -> pipeline.run(Input.of("text", "streams")));
        assertEquals("n takes a number up to 5, but got 7", refused.getCause().getMessage());
        assertEquals(Optional.of("sizes"), StepPath.stepOf(refused.getMessage()));
        assertEquals(List.of("flows.deep", "flows.times"), List.copyOf(types.check(flow).used().keySet()));
    }

    @Test
    void aFailureTellsWhichStepUsesTheFlow() throws Exception
    {
        var types = TYPES.with(Map.of("one", read("""
            steps:
              text:  { type: flow.input-string, config: { key: text } }
              greet: { type: words.greet, in: text, nonFatal: true }
              out:   { type: flow.collect, in: greet, config: { name: out } }
            """)));
        var told = new ArrayList<String>();
        var flow = read("steps: { a: { type: flows.one, config: { text: ada } }, b: { type: flows.one, config: { text: bob } } }");
        Flow.createPipeline(types.check(flow).build(WORDS.with(new Greeter(null)), FlowTypes.FLOW.with((step, letter) -> told.add(step + " " + letter.value())))).run();
        assertEquals(List.of("a/greet ada", "b/greet bob"), told.stream().sorted().toList());
    }

    @Test
    void whatIsWrongWithAFlowThatIsAStep() throws Exception
    {
        var types = TYPES.with(Map.of(
            "inputs", read(INPUTS),
            "wrong", read("steps: { a: { type: words.greet } }"),
            "itself", read("steps: { a: { type: flows.itself } }"),
            "ping", read("steps: { a: { type: flows.pong } }"),
            "pong", read("steps: { b: { type: flows.ping } }")
        ));
        assertEquals(List.of(
            "missing: its input who isn't linked, and has no value",
            "both who: is set twice: by the link from ada, and as a setting. Remove one of them",
            "typed unknown: isn't one of the settings",
            "typed times: takes a number from 1 to 9.5, but got 12",
            "options: maxParallelism is for a stream, and flows.inputs is a flow",
            "options: nonFatal can't be used on flows.inputs, which is a flow",
            "wrong: its flow has a problem: a: its input value isn't linked",
            "itself: its flow has a problem: a: a flow can't be a step of itself: flows.itself",
            "ping: its flow has a problem: a: its flow has a problem: b: a flow can't be a step of itself: flows.ping",
            "gone: there is no type flows.gone"
        ), types.check(read("""
            steps:
              ada:     { type: flow.input-string, config: { key: name } }
              good:    { type: flows.inputs, in: ada, config: { who: "", times: 3, day: 2026-12-26, tone: loud } }
              missing: { type: flows.inputs }
              both:    { type: flows.inputs, in: ada, config: { who: bob } }
              typed:   { type: flows.inputs, in: ada, config: { times: 12, unknown: 1 } }
              options: { type: flows.inputs, in: ada, maxParallelism: 2, nonFatal: true }
              wrong:   { type: flows.wrong }
              itself:  { type: flows.itself }
              ping:    { type: flows.ping }
              gone:    { type: flows.gone }
            """)).problems().stream().map(Problem::toString).toList());
    }

    /* The shared connection is opened once for both. Another one of the flow, under a name that both have, stays its own */
    @Test
    void aFlowThatIsAStepHasItsConnections() throws Exception
    {
        var closed = new ArrayList<String>();
        var shared = connections("store: { type: shelf, config: { place: cellar } }");
        var types = new FlowTypes(List.of(new Shelves(name("shelf"), closed))).with(Map.of("connected", read(CONNECTED).within(shared)));
        var flow = read("""
            connections:
              backup: { type: shelf, config: { place: loft } }
            steps:
              at:     { type: shelf.at, config: { name: saw } }
              mine:   { type: shelf.find, connection: store, in: at }
              other:  { type: shelf.find, connection: backup, in: at }
              theirs: { type: flows.connected }
              a:      { type: flow.collect, in: mine, config: { name: mine } }
              b:      { type: flow.collect, in: other, config: { name: other } }
              c:      { type: flow.collect, in: theirs.found, config: { name: found } }
              d:      { type: flow.collect, in: theirs.copied, config: { name: copied } }
            """).within(shared);
        assertEquals(List.of(), types.check(flow).problems());
        try (var open = types.check(flow).connect(key -> Optional.of("the key " + key))) {
            var output = Flow.createPipeline(types.check(flow).build(open.and())).run();
            assertEquals(
                List.of("saw from cellar", "saw from loft", "hammer from cellar", "hammer from attic with the key ATTIC"),
                Stream.of("mine", "other", "found", "copied").map(output::get).toList()
            );
        }
        assertEquals(List.of("cellar", "loft", "attic"), closed);

        var refused = problems(() -> types.check(flow).connect(_ -> Optional.empty()));
        assertEquals(1, refused.size());
        assertTrue(refused.getFirst().startsWith("the connection theirs/backup: "), refused.toString());
    }

    /* Each use has its own changes, and the flow stays as it is for the one that has none */
    @Test
    void aFlowThatIsAStepIsChangedInside() throws Exception
    {
        var types = TYPES.with(Map.of(
            "greeting", read(GREETING),
            "deep", read("""
                steps:
                  text:   { type: flow.input-string, config: { key: text } }
                  greet:  { type: flows.greeting, in: text, inside: { sides: { config: { longest: 4 } } } }
                  result: { type: flow.collect, in: greet, config: { name: result } }
                """)
        ));
        var flow = read("""
            steps:
              given:   { type: flow.input-string, config: { key: sentence } }
              same:    { type: flows.greeting, in: given }
              longer:  { type: flows.greeting, in: given, inside: { sides: { config: { longest: 5 } } } }
              comma:   { type: flows.greeting, in: given, inside: { split: { config: { separator: "," }, maxParallelism: 1 }, sides: } }
              deep:    { type: flows.deep, in: given }
              deeper:  { type: flows.deep, in: given, inside: { greet: { inside: { split: { config: { separator: "," } } } } } }
              a:       { type: flow.collect, in: same, config: { name: same } }
              b:       { type: flow.collect, in: longer, config: { name: longer } }
              c:       { type: flow.collect, in: comma, config: { name: comma } }
              d:       { type: flow.collect, in: deep, config: { name: deep } }
              e:       { type: flow.collect, in: deeper, config: { name: deeper } }
            """);
        assertEquals(List.of(), types.check(flow).problems());
        var output = Flow.createPipeline(types.check(flow).build(WORDS.with(new Greeter("hi")))).run(Input.of("sentence", "word,a world,streams"));
        assertEquals(List.of(
            List.of("hi word,a", "hi world,streams"),
            List.of("hi word,a", "hi world,streams"),
            List.of("hi a world", "hi streams", "hi word"),
            List.of("hi word,a", "hi world,streams"),
            List.of("hi a world", "hi streams")
        ), Stream.of("same", "longer", "comma", "deep", "deeper").map(name -> ((Collection<?>) output.get(name)).stream().map(Object::toString).sorted().toList()).toList());

        /* As it is in its flow, whatever is changed */
        var split = types.check(flow).inside("comma").nodes().getFirst();
        assertEquals("split", split.label().orElseThrow());
        assertEquals(" ", split.step().orElseThrow().config().get("separator").asString());
        assertEquals(Optional.of(4), split.step().orElseThrow().maxParallelism());
        assertEquals(types.check(flow).inside("same"), types.check(read("steps: { same: { type: flows.greeting, inside: { split: { config: { separator: } }, gone: } } }")).inside("same"));
    }

    /* What goes around a step is replaced as a whole, so that some of it can be taken off */
    @Test
    void aStepInsideIsCalledThroughSomethingElse() throws Exception
    {
        var source = Map.of(
            "bare", read("steps: { call: { type: line.call }, result: { type: flow.collect, in: call, config: { name: result } } }"),
            "wrapped", read("steps: { call: { type: line.call, with: { line.instead: { word: nobody } } }, result: { type: flow.collect, in: call, config: { name: result } } }")
        );
        assertEquals("answer 3", answerOf("{ type: flows.bare, inside: { call: { with: { line.again: { times: 3 } } } } }", source));
        assertEquals("nobody", answerOf("{ type: flows.wrapped }", source));
        assertThrows(RunException.class, () -> answerOf("{ type: flows.wrapped, inside: { call: { with: {} } } }", source));
        assertNull(answerOf("{ type: flows.wrapped, inside: { call: { with: {}, nonFatal: true } } }", source));
    }

    private static Object answerOf(String step, Map<String, FlowDefinition> flows) throws Exception
    {
        var flow = read("steps: { used: %s, result: { type: flow.collect, in: used, config: { name: result } } }".formatted(step));
        return Flow.createPipeline(new FlowTypes(List.of(new Line(new AtomicInteger()))).with(flows).check(flow).build()).run().get("result");
    }

    /* The connection is one of the flow that changes the step, even if the other has one of that name */
    @Test
    void aStepInsideTakesAnotherConnection() throws Exception
    {
        var closed = new ArrayList<String>();
        var types = new FlowTypes(List.of(new Shelves(name("shelf"), closed))).with(Map.of(
            "connected", read(CONNECTED).within(connections("store: { type: shelf, config: { place: cellar } }")),
            "around", read("steps: { a: { type: flows.connected }, b: { type: flow.collect, in: a.found, config: { name: found } } }")
        ));
        var flow = read("""
            connections:
              store:  { type: shelf, config: { place: garage } }
              backup: { type: shelf, config: { place: loft } }
            steps:
              at:     { type: shelf.at, config: { name: saw } }
              mine:   { type: shelf.find, connection: store, in: at }
              theirs: { type: flows.connected, inside: { found: { connection: store } } }
              deep:   { type: flows.around, inside: { a: { inside: { found: { connection: backup }, copied: { connection: store } } } } }
              a:      { type: flow.collect, in: mine, config: { name: mine } }
              c:      { type: flow.collect, in: theirs.found, config: { name: found } }
              d:      { type: flow.collect, in: theirs.copied, config: { name: copied } }
              e:      { type: flow.collect, in: deep, config: { name: deep } }
            """);
        assertEquals(List.of(), types.check(flow).problems());
        try (var open = types.check(flow).connect(key -> Optional.of("the key " + key))) {
            var output = Flow.createPipeline(types.check(flow).build(open.and())).run();
            assertEquals(
                List.of("saw from garage", "hammer from garage", "hammer from attic with the key ATTIC", "hammer from loft"),
                Stream.of("mine", "found", "copied", "deep").map(output::get).toList()
            );
        }
        /* One client for each place, however many flows use it. Nobody uses the cellar */
        assertEquals(List.of("attic", "garage", "loft"), closed.stream().sorted().toList());
    }

    @Test
    void whatIsWrongWithAChangeIsTold() throws Exception
    {
        var types = new FlowTypes(List.of(WORDS, new Line(new AtomicInteger()), new Shelves(name("shelf"), new ArrayList<>()), new Shelves(name("box"), new ArrayList<>()))).with(Map.of(
            "greeting", read(GREETING),
            "connected", read(CONNECTED).within(connections("store: { type: shelf, config: { place: cellar } }")),
            "only", read("connections: { mine: { type: shelf, config: { place: attic } } }\nsteps: { at: { type: shelf.at, config: { name: saw } }, found: { type: shelf.find, in: at }, again: { type: shelf.find, in: found } }"),
            "deep", read("steps: { greet: { type: flows.greeting, config: { text: some words } } }")
        ));
        assertEquals(List.of(
            "greet inside.split.maxParallelism: isn't one of the settings",
            "greet inside.sides.longest: takes a whole number, but got long",
            "greet inside.shout.with.line.again.times: takes 1 or more, but got 0",
            "greet inside.all: nonFatal can't be used on flow.all, which is of the kind accumulate",
            "greet inside.gone: changes a step that flows.greeting doesn't have",
            "greet inside.text: can't be changed: it is an input or a result of flows.greeting",
            "missing inside.split.separator: is missing",
            "deep inside.greet.inside.sides.longest: takes a whole number, but got long",
            "deep inside.greet.inside.gone: changes a step that flows.greeting doesn't have",
            "stored inside.found: there is no connection nowhere",
            "stored inside.copied: the connection crate is of the type box, and shelf.find takes one of the type shelf",
            "plain: inside is for a flow, and words.length isn't one"
        ), types.check(read("""
            connections:
              crate: { type: box, config: { place: hall } }
              shelf: { type: shelf, config: { place: hall } }
            steps:
              text:    { type: flow.input-string, config: { key: name } }
              greet:
                type: flows.greeting
                in: text
                inside:
                  sides: { config: { longest: long } }
                  split: { config: { maxParallelism: 2 } }
                  shout: { with: { line.again: { times: 0 } } }
                  all:   { nonFatal: true }
                  gone:  { config: { longest: 2 } }
                  text:  { config: { default: ada } }
              missing: { type: flows.greeting, in: text, inside: { split: { config: { separator: } } } }
              deep:    { type: flows.deep, inside: { greet: { inside: { sides: { config: { longest: long } }, gone: } } } }
              stored:  { type: flows.connected, inside: { found: { connection: nowhere }, copied: { connection: crate } } }
              only:    { type: flows.only, inside: { again: { connection: shelf } } }
              plain:   { type: words.length, in: text, inside: { split: } }
            """)).problems().stream().map(Problem::toString).toList());
    }

    @Test
    void aFlowIsDescribedAsAnyType() throws Exception
    {
        var types = TYPES.with(Map.of("inputs", read(INPUTS), "greeting", read(GREETING)));
        var module = types.describe().getLast();
        assertEquals("flows", module.name());
        assertEquals("flow", TYPES.describe().getFirst().name());
        assertTrue(TYPES.describe().stream().noneMatch(one -> one.name().equals("flows")));

        var inputs = module.types().stream().filter(type -> type.type().equals("flows.inputs")).findFirst().orElseThrow();
        assertEquals(Kind.SLICE, inputs.kind());
        assertEquals(List.of("who", "times", "day", "tone"), inputs.inputs().stream().map(TypeDescription.Input::name).toList());
        assertTrue(inputs.inputs().get(1).accepts().contains(Integer.class));
        assertTrue(inputs.inputs().stream().allMatch(TypeDescription.Input::isSetting));
        assertEquals(List.of("greeted: String", "other: BigDecimal"), inputs.outputs().stream().map(output -> output.name() + ": " + output.type().getSimpleName()).toList());
        assertEquals("[\"who\"]", inputs.settings().get("required").toString());
        assertEquals(2, inputs.settings().at("/properties/times/default").asInt());
        assertEquals(List.of(), inputs.options());
    }

    @Test
    void theStepsOfAFlowAreTold() throws Exception
    {
        var types = TYPES.with(Map.of("greeting", read(GREETING)));
        var inside = types.check(read("steps: { one: { type: flows.greeting } }")).inside("one");
        assertEquals(Map.of("text", "in0"), inside.inputs());
        assertEquals(List.of("split stream words.split [in0]", "sides slice words.by-length [n0]", "shout pipe words.greet [n1]", "all accumulate flow.all [n2]"),
            inside.nodes().stream().map(node -> node.label().orElseThrow() + " " + node.kind() + " " + node.at().orElseThrow() + " " + node.from()).toList());
        assertEquals(Map.of("result", "n3"), inside.outputs());
    }

    @Test
    void aTextThatCannotBeReadTellsWhere()
    {
        assertEquals(Map.of(), FlowDefinition.ofYaml(" ").steps());
        assertEquals(Map.of(), FlowDefinition.ofYaml("# nothing yet").steps());
        assertEquals("Line 3", problems(() -> FlowDefinition.ofYaml("steps:\n  a: { type: b }\n  c: { type: d")).getFirst().substring(0, 6));
    }

    /** The settings that name an input, with the input of their step that they are, if they are one. */
    private static List<String> takers(RunInput input)
    {
        return input.takenBy().stream().map(one -> one.step() + " " + one.setting() + one.input().map(" -> "::concat).orElse("")).toList();
    }

    /** In their order, which matters. */
    private static Map<String, FlowDefinition.Branch> branches(String text)
    {
        var branches = new LinkedHashMap<String, FlowDefinition.Branch>();
        branches.put("some", new FlowDefinition.Branch(Optional.of(text), null, null));
        branches.put("more", new FlowDefinition.Branch(null, Optional.of(text), null));
        branches.put("others", new FlowDefinition.Branch(null, null, Optional.of(text)));
        branches.put("all", new FlowDefinition.Branch(null, null, null));
        return branches;
    }

    private static List<String> problems(Executable refused)
    {
        return assertThrows(InvalidFlow.class, refused).problems().stream().map(Problem::toString).toList();
    }

    private static Map<String, FlowDefinition.Connection> connections(String yaml)
    {
        return FlowDefinition.ofYaml("connections:\n" + yaml.indent(2)).connections();
    }

    private static FlowDefinition read(String yaml) throws Exception
    {
        return FlowDefinition.ofYaml(yaml);
    }

    private static ModuleName name(String localName)
    {
        return ModuleName.of(ModuleName.NOLEME, localName);
    }

    private static Stream<TypeDescription> described(FlowTypes types)
    {
        return types.describe().stream().flatMap(module -> module.types().stream());
    }

    /* Stands for a client: something that a file can't hold. Without a word, it fails, and so it does for a name it doesn't greet */
    private record Greeter(String word, String except)
    {
        Greeter(String word)
        {
            this(word, "");
        }

        String greet(String name)
        {
            if (name.equals(this.except))
                throw new IllegalArgumentException("not " + name);
            return this.word.concat(" ") + name;
        }
    }

    private record Words(ModuleName name) implements FlowModule<Greeter>
    {
        @Override
        public String description()
        {
            return "Of a test";
        }

        @Override
        public Class<Greeter> needs()
        {
            return Greeter.class;
        }

        @Override
        public List<NodeType<Greeter, ?>> types()
        {
            return List.of(
                NodeType.of("greet", "Greets", Greet.class),
                NodeType.of("repeat", "Repeats words", Repeat.class),
                NodeType.of("is-short", "Tells if a word is short", IsShort.class),
                NodeType.of("length", "Counts letters", Length.class),
                NodeType.of("split", "Streams the words", Split.class),
                NodeType.of("by-length", "Tells the long words from the others", ByLength.class)
            );
        }

        public record Greet(Greeter greeter) implements Transformer<String, String>
        {
            @Override
            public String transform(String name)
            {
                return this.greeter.greet(name);
            }
        }
        public record IsShort() implements Transformer<String, Boolean>
        {
            @Override
            public Boolean transform(String word)
            {
                return word.length() < 3;
            }
        }
        public record Length() implements Transformer<String, Integer>
        {
            @Override
            public Integer transform(String word)
            {
                return word.length();
            }
        }
        public record Split(String separator) implements Transformer<Object, Generator<String>>
        {
            @Override
            public Generator<String> transform(Object text)
            {
                var words = Arrays.asList(text.toString().split(this.separator)).iterator();
                return () -> words.hasNext() ? Next.item(words.next()) : Next.end();
            }
        }
        public static final class ByLength extends Slice<FlowOut<String>, Sides>
        {
            private final int longest;

            public ByLength(@JsonPropertyDescription("Of the short ones") int longest, Optional<Duration> after)
            {
                this.longest = longest;
            }

            @Override
            protected Sides define(FlowOut<String> words)
            {
                return new Sides(
                    words.interruptIf(word -> word.length() > this.longest).pipe(word -> word),
                    words.interruptIf(word -> word.length() <= this.longest).pipe(word -> word)
                );
            }
        }
        record Repeated(String word, @JsonProperty(defaultValue = "2") @Limits(min = 1, max = 9) int times) {}
        enum End { UP, DOWN }
        public record Repeat(List<Repeated> words, Optional<Map<String, End>> ends) implements Extractor<String>
        {
            public Repeat
            {
                if (words.stream().mapToInt(Repeated::times).sum() > 10)
                    throw new IllegalArgumentException("too many words");
            }

            @Override
            public String extract()
            {
                return this.words.stream().flatMap(word -> Collections.nCopies(word.times(), word.word()).stream()).collect(Collectors.joining(" "));
            }
        }
        record Sides(FlowOut<String> left, FlowOut<String> right) {}
    }

    /** Someone who only answers the third call. */
    private record Line(AtomicInteger calls) implements FlowModule<None>
    {
        @Override
        public ModuleName name()
        {
            return FlowTypesTest.name("line");
        }

        @Override
        public String description()
        {
            return "Of a test";
        }

        @Override
        public Class<None> needs()
        {
            return None.class;
        }

        @Override
        public List<NodeType<None, ?>> types()
        {
            return List.of(new NodeType<>("call", "Calls", Kind.FROM, List.of(), List.of(new Port("value", String.class)), None.class, (_, _, _) -> Flow.from(() -> {
                if (this.calls.incrementAndGet() < 3)
                    throw new IllegalStateException("no answer");
                return "answer " + this.calls.get();
            })));
        }

        @Override
        public List<WrapperType> wrappers()
        {
            return List.of(WrapperType.of("again", "Calls again", Again.class), WrapperType.of("instead", "Answers with a word", Instead.class));
        }

        public record Again(@JsonProperty(defaultValue = "2") @Limits(min = 1) int times) implements Wrapper
        {
            @Override
            public Object call(Callable<Object> step) throws Exception
            {
                for (int i = 1; ; i++)
                {
                    try {
                        return step.call();
                    }
                    catch (IllegalStateException e) {
                        if (i == this.times)
                            throw e;
                    }
                }
            }
        }
        public record Instead(String word) implements Wrapper
        {
            @Override
            public Object call(Callable<Object> step) throws Exception
            {
                try {
                    return step.call();
                }
                catch (IllegalStateException _) {
                    return this.word;
                }
            }
        }
    }

    /** A module whose resource can be made from a connection, and tells when it is closed. */
    private record Shelves(ModuleName name, List<String> closed) implements FlowModule<Shelves.Shelf>
    {
        @Override
        public String description()
        {
            return "Of a test";
        }

        @Override
        public Class<Shelf> needs()
        {
            return Shelf.class;
        }

        @Override
        public Optional<ConnectionType<Shelf, ?>> connection()
        {
            return Optional.of(new ConnectionType<>("A shelf", Place.class, (c, secrets) -> new Shelf(c.place(), c.key().map(key -> secrets.require(key.secret())), this.closed)));
        }

        @Override
        public List<NodeType<Shelf, ?>> types()
        {
            return List.of(
                NodeType.of("at", "Names a thing", Named.class),
                NodeType.of("find", "Finds a thing", Find.class)
            );
        }

        record Shelf(String place, Optional<String> key, List<String> closed) implements AutoCloseable
        {
            Shelf
            {
                if (place.equals("a missing library"))
                    throw new NoClassDefFoundError(place);
            }

            @Override
            public void close()
            {
                if (this.place.equals("stuck"))
                    throw new IllegalStateException(this.place);
                this.closed.add(this.place);
            }
        }

        record Place(String place, Optional<Secret> key) {}
        public record Named(String name) implements Extractor<String>
        {
            @Override
            public String extract()
            {
                return this.name;
            }
        }
        public record Find(Shelf shelf) implements Transformer<String, String>
        {
            @Override
            public String transform(String thing)
            {
                return thing + " from " + this.shelf.place() + this.shelf.key().map(" with "::concat).orElse("");
            }
        }
    }

    private record WrongDefault(@JsonProperty(defaultValue = "a few") int times) {}

    private record Holding(Class<? extends Record> settings) implements FlowModule<None>
    {
        @Override
        public ModuleName name()
        {
            return FlowTypesTest.name("holding");
        }

        @Override
        public String description()
        {
            return "Of a test";
        }

        @Override
        public Class<None> needs()
        {
            return None.class;
        }

        @Override
        public List<NodeType<None, ?>> types()
        {
            return List.of(new NodeType<>("x", "", Kind.PIPE, List.of(new Port("value", Object.class)), List.of(), this.settings, (_, _, in) -> in.getFirst()));
        }

        enum Color { @JsonProperty("light-blue") LIGHT_BLUE, RED }

        record Client(HttpClient http) {}
        record Wait(@Limits(min = 1) Duration time) {}
        record Dyed(Color color) {}
    }
}
