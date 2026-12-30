package com.noleme.flow.connect.module.internal.core;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.Watermarks;
import com.noleme.flow.Window;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.run.StepPath;
import com.noleme.flow.connect.module.run.Watcher;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.connect.module.settings.Multiline;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.slice.FlowGroupByPeriod;
import com.noleme.flow.connect.module.step.FlowAddMatches;
import com.noleme.flow.connect.module.step.FlowEnrichItem;
import com.noleme.flow.connect.module.step.FlowJoinLists;
import com.noleme.flow.connect.module.step.FlowMergeItems;
import com.noleme.flow.connect.module.step.FlowMergeLatest;
import com.noleme.flow.connect.module.step.FlowPairValues;
import com.noleme.flow.connect.module.step.FlowReadField;
import com.noleme.flow.connect.module.step.FlowReadKey;
import com.noleme.flow.connect.module.step.FlowReadTime;
import com.noleme.flow.connect.module.step.FlowSlowDown;
import com.noleme.flow.connect.module.step.FlowSplitText;
import com.noleme.flow.connect.module.step.FlowStreamItems;
import com.noleme.flow.connect.module.type.Kind;
import com.noleme.flow.connect.module.type.NodeType;
import com.noleme.flow.connect.module.type.NodeType.Port;
import com.noleme.flow.connect.module.variable.VariableProvider;
import com.noleme.flow.interruption.InterruptionException;
import com.noleme.flow.node.Node;
import com.noleme.flow.slice.SliceApplication;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * The types that every file has. Those with settings of their own here are what noleme-flow does itself, and the others are classes.
 */
public final class CoreModule implements FlowModule<Watcher>
{
    public static final FlowModule<Watcher> FLOW = new CoreModule();

    private CoreModule() {}

    @Override
    public ModuleName name()
    {
        return ModuleName.of(ModuleName.NOLEME, "flow");
    }

    @Override
    public String description()
    {
        return "The core steps: inputs and results of a run, and ways to stream, join, group and stop values.\n\nAny setting of any step can use an input of the run, written `${key}`, as in `crawled/${day}.csv`, or a variable, such as `${now.date}`.";
    }

    @Override
    public List<VariableProvider> variables()
    {
        return CoreVariable.ALL;
    }

    @Override
    public Optional<Pictogram> pictogram()
    {
        return Optional.of(new Pictogram("M3 12h5c5 0 3-6 8-6h5M8 12c5 0 3 6 8 6h5M18 3l3 3-3 3M18 15l3 3-3 3"));
    }

    @Override
    public Class<Watcher> needs()
    {
        return Watcher.class;
    }

    @Override
    public List<NodeType<Watcher, ?>> types()
    {
        var value = new Port("value", Object.class);
        var other = new Port("other", Object.class);

        return List.of(
            input("input-string", "A single-line text, asked for at each run", String.class, FlowInput.Line.class),
            input("input-text", "A multi-line text, asked for at each run", String.class, FlowInput.Text.class),
            input("input-number", "A number, asked for at each run", BigDecimal.class, FlowInput.Number.class),
            input("input-date", "A date, asked for at each run", LocalDate.class, FlowInput.Date.class),
            input("input-boolean", "True or false, asked for at each run", Boolean.class, FlowInput.Flag.class),
            input("input-choice", "One of several options, asked for at each run", String.class, FlowInput.Choice.class),
            input("input-list", "A list of texts or JSON values, asked for at each run. Use `flow.each` to stream its items", Collection.class, FlowInput.Many.class),
            input("input-json", "Any value in JSON, such as an object, asked for at each run", Object.class, FlowInput.Json.class),
            new NodeType<>("collect", "Keeps a value as a result of the run. For the items of a stream, use `flow.collect-all`", Kind.COLLECT, List.of(value), List.of(), Collect.class, (_, c, in) -> out(in, 0).collect(c.name())),
            new NodeType<>("collect-all", "Keeps all the items of a stream as one result: a list", Kind.COLLECT, List.of(value), List.of(), CollectAll.class, (_, c, in) -> out(in, 0).accumulate().collect(c.name())),
            new NodeType<>("wait-for", "Passes a value on once another step has finished", Kind.WAIT_FOR, List.of(value, other), List.of(value), None.class, (_, _, in) -> passed(out(in, 0).waitFor((Node) in.get(1)))),
            new NodeType<>("interrupt-if", "Stops a value when a condition is true: the steps after it don't run for that value", Kind.JOIN, List.of(value, new Port("condition", Boolean.class)), List.of(value), Condition.class,
                (_, c, in) -> out(in, 0).join(out(in, 1), (passing, condition) -> {
                    if (condition.equals(c.when()))
                        throw InterruptionException.interrupt();
                    return passing;
                })),
            new NodeType<>("or", "Takes the first value, or the second one if the first was stopped", Kind.OR, List.of(value, other), List.of(value), None.class, (_, _, in) -> passed(out(in, 0).or(out(in, 1)))),
            new NodeType<>("or-else", "Replaces a stopped value with a default, written in the flow", Kind.OR, List.of(value), List.of(value), Fallback.class, (_, c, in) -> passed(out(in, 0).orElse(c::value))),
            new NodeType<>("all", "Gathers the items of a stream into a list", Kind.ACCUMULATE, List.of(value), List.of(new Port("value", Collection.class)), None.class, (_, _, in) -> out(in, 0).accumulate()),
            new NodeType<>("count", "Counts the items of a stream", Kind.ACCUMULATE, List.of(value), List.of(new Port("value", Integer.class)), None.class, (_, _, in) -> out(in, 0).accumulate(Collection::size)),
            written("text", "A fixed text, written in the flow", String.class, Text.class, Text::text),
            written("number", "A fixed number, written in the flow", BigDecimal.class, Number.class, Number::number),
            written("date", "A fixed date, written in the flow", LocalDate.class, Date.class, Date::date),
            written("list", "A fixed list, written in the flow. Use `flow.each` to stream its items", Collection.class, Many.class, Many::items),
            /* A sink, whose kind tells that there is something to show */
            new NodeType<Watcher, Sample>("sample", "Shows the latest values that go through an output, while the flow runs too. Unlike `flow.collect`, it works inside a stream", Kind.SAMPLE, List.of(value), List.of(), Sample.class,
                (watcher, c, in) -> {
                    var step = StepPath.of(SliceApplication.current().flatMap(SliceApplication::slice).orElseThrow());
                    var name = StepPath.of(c.name());
                    return out(in, 0).sink(seen -> watcher.saw(step, name, c.last(), seen));
                }),
            NodeType.of("slow-down", "Waits before passing each value on, to watch a run step by step", FlowSlowDown.class),
            NodeType.of("join", "Joins two lists: by key, end to end, and in other ways", FlowJoinLists.class, "value", "other"),
            NodeType.of("enrich", "Adds fields to an item from the list entry that has the same key, such as a customer to each order", FlowEnrichItem.class, "value", "list"),
            NodeType.of("pair", "Groups two values into one, each under a name", FlowPairValues.class, "value", "other"),
            NodeType.of("merge", "Merges the fields of two items into one", FlowMergeItems.class, "value", "other"),
            new NodeType<>("join-streams", "Joins the items of two streams that share a key and are close in time. Items need a time: Kafka records have one, and `flow.timed` adds one", Kind.JOIN, List.of(value, other), List.of(new Port("value", JsonNode.class)), Streams.class,
                (_, c, in) -> joined(out(in, 0), out(in, 1), c)),
            new NodeType<>("timed", "Gives each item of a stream a time, for the steps that group or join by time", Kind.PIPE, List.of(value), List.of(value), Time.class,
                (_, c, in) -> out(in, 0).timed(new FlowReadTime<>(c.field()), Watermarks.bounded(c.late()))),
            NodeType.of("per-period", "Groups the items of a stream by period. A period that isn't over is left for the next run", FlowGroupByPeriod.class),
            NodeType.of("each", "Streams the items of a list", FlowStreamItems.class),
            NodeType.of("split", "Splits a text into a list, at a separator and at line ends. Empty parts are dropped", FlowSplitText.class),
            NodeType.of("field", "Takes one field of an item. Fails if the item doesn't have it", FlowReadField.class)
        );
    }

    private static <I extends Record & FlowInput> NodeType<Watcher, I> input(String name, String description, Class<?> type, Class<I> settings)
    {
        return new NodeType<>(name, description, Kind.INPUT, List.of(), List.of(new Port("value", type)), settings, (_, asked, _) -> Flow.from(asked.key()));
    }

    /** What a file has itself. */
    private static <O, C extends Record> NodeType<Watcher, C> written(String name, String description, Class<O> type, Class<C> settings, Function<C, O> value)
    {
        return new NodeType<>(name, description, Kind.FROM, List.of(), List.of(new Port("value", type)), settings, (_, c, _) -> Flow.from(() -> value.apply(c)));
    }

    private static FlowOut<JsonNode> joined(FlowOut<Object> items, FlowOut<Object> others, Streams c)
    {
        var window = Window.within(c.within(), others);
        var key = new FlowReadKey<>(c.on());
        var otherKey = new FlowReadKey<>(c.otherOn().orElse(c.on()));
        return switch (c.which()) {
            case EACH -> items.join(window.on(key, otherKey), new FlowMergeItems<>());
            case LATEST -> items.join(window.latest().on(key, otherKey), new FlowMergeLatest<>());
            case ALL -> items.join(window.all().on(key, otherKey), new FlowAddMatches<>());
        };
    }

    /** A listener isn't told of what only passes a value on: this one is, for the values to be counted. */
    public static FlowOut<Object> passed(FlowOut<Object> node)
    {
        return node.pipe(value -> value);
    }

    @SuppressWarnings("unchecked")
    private static FlowOut<Object> out(List<Object> inputs, int index)
    {
        return (FlowOut<Object>) inputs.get(index);
    }

    /** What a run gives. Of a flow that is a step, it is an output instead. */
    public sealed interface Result
    {
        String name();
    }
    public record Collect(@JsonPropertyDescription("The name of the result") String name) implements Result {}
    public record CollectAll(@JsonPropertyDescription("The name of the result") String name) implements Result {}
    public record Condition(@JsonPropertyDescription("Whether to stop values when the condition is true or false") @JsonProperty(defaultValue = "true") boolean when) {}
    public record Text(@Multiline String text) {}
    public record Number(BigDecimal number) {}
    public record Date(LocalDate date) {}
    public record Many(@JsonPropertyDescription("The items: text, numbers or any other YAML value") List<Object> items) {}
    public record Sample(
        String name,
        @JsonPropertyDescription("How many of the latest values to keep. The others are only counted") @JsonProperty(defaultValue = "5") @Limits(min = 1, max = 1000) int last
    ) {}
    public record Fallback(@JsonPropertyDescription("The value to continue with: text, a number or any other YAML value") Object value) {}
    public record Time(
        @JsonPropertyDescription("The field with the time of each item, such as `2026-12-26T08:00:00Z` or `2026-12-26`") String field,
        @JsonPropertyDescription("How late an item can arrive and still be counted") @JsonProperty(defaultValue = "PT1M") Duration late
    ) {}
    public enum Which { EACH, LATEST, ALL }
    public record Streams(
        @JsonPropertyDescription("The field to match on") String on,
        @JsonPropertyDescription("The name of this field in the other stream, if it differs") Optional<String> otherOn,
        @JsonPropertyDescription("The maximum time between two matching items, whichever comes first. `LATEST` and `ALL` wait that long after an item before giving it, as a match can still come") Duration within,
        @JsonPropertyDescription("`EACH` gives one item per match, and nothing without a match. `LATEST` gives each item of the first stream with its last match. `ALL` gives each item with every match, in the field `matches`") @JsonProperty(defaultValue = "EACH") Which which
    ) {}
}
