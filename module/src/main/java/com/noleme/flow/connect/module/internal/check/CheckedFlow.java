package com.noleme.flow.connect.module.internal.check;

import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.description.RunInput;
import com.noleme.flow.connect.module.internal.core.FlowInput;
import com.noleme.flow.connect.module.type.NodeType;
import com.noleme.flow.connect.module.type.NodeType.Port;
import com.noleme.flow.io.input.Input;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.SequencedSet;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * What is known of a flow without any resource: its steps, ready to be made, and all that is wrong with it. See {@link FlowCheck}.
 *
 * @param steps each after those it follows. One that has a problem isn't there
 * @param inputs what its runs are given, by key, in the order of its steps
 * @param results what its runs give, by name, in the order of its steps
 * @param taken the settings of each step that name an input or a variable, by the step
 * @param flows those that its steps are, by the names of the steps
 * @param connections the names of those that its steps use, which are there and of the right type
 * @param awaited the settings that only a run can fill. Nothing is wrong with them, but there is nothing to make without it
 */
public record CheckedFlow(
    FlowDefinition definition,
    SequencedMap<String, ReadyStep> steps,
    SequencedMap<String, Asked> inputs,
    SequencedMap<String, Result> results,
    Map<String, Set<Taken>> taken,
    Map<String, CheckedFlow> flows,
    Set<String> connections,
    List<Problem> problems,
    List<Problem> awaited
)
{
    /** @param step the first that asks for it */
    public record Asked(String step, FlowInput input) {}

    /** @param setting where the key is in the step, as a problem tells it */
    public record Taken(String key, String setting) {}

    /** @param step the one that keeps it */
    public record Result(String step, Link value) {}

    /** @param name what comes before it tells which flow it is for: {@code orders/shop}, for the step {@code orders} */
    public record Used(String name, Shared shared) {}

    /** A connection of a flow. Another flow that has the same one, under the same name, shares it. */
    public record Shared(String name, FlowDefinition.Connection connection) {}

    /** What it takes and gives when it is a step. */
    public Ports ports()
    {
        return new Ports(
            this.inputs.values().stream().map(asked -> new Port(asked.input().key(), asked.input().taken())).toList(),
            this.results.entrySet().stream().map(result -> new Port(result.getKey(), result.getValue().value().output().type())).toList()
        );
    }

    /** What names an input, by its key. */
    public List<RunInput.Taker> takersOf(String key)
    {
        return this.definition.steps().keySet().stream()
            .flatMap(step -> this.taken.get(step).stream()
                .filter(one -> one.key().equals(key))
                .map(one -> new RunInput.Taker(step, one.setting(), Optional.ofNullable(this.flows.get(step)).flatMap(used -> used.inputOf(one.setting())))))
            .toList()
        ;
    }

    /** The variables that its settings name, and those of the flows that it uses. */
    public SequencedSet<String> variables()
    {
        SequencedSet<String> names = new LinkedHashSet<>();
        this.definition.steps().keySet().forEach(step -> this.taken.get(step).stream().map(Taken::key).filter(key -> !this.inputs.containsKey(key)).forEach(names::add));
        this.flows.values().forEach(flow -> names.addAll(flow.variables()));
        return names;
    }

    /** The input that a setting of the step which is this flow gives a value to. It may be a list. */
    private Optional<String> inputOf(String setting)
    {
        return this.inputs.keySet().stream().filter(key -> setting.equals(key) || setting.startsWith(key + "[")).findFirst();
    }

    /** The steps of a type, such as {@code orders/split} for one of a flow that is a step. */
    public Stream<String> stepsOf(Predicate<NodeType<?, ?>> type)
    {
        return this.steps.entrySet().stream().flatMap(step -> switch (step.getValue()) {
            case ReadyStep.OfModule<?, ?> one -> type.test(one.declared().type()) ? Stream.of(step.getKey()) : Stream.empty();
            case ReadyStep.OfFlow used -> used.flow().stepsOf(type).map(inner -> step.getKey() + "/" + inner);
        });
    }

    /** The connections of its steps, and of those of the flows that it uses. */
    public List<Used> allConnections()
    {
        List<Used> all = new ArrayList<>();
        this.connections.forEach(name -> all.add(new Used(name, this.shared(name))));
        this.flows.forEach((key, flow) -> flow.allConnections().forEach(one -> all.add(new Used(key + "/" + one.name(), one.shared()))));
        return all;
    }

    /** @param connection one of {@link #connections} */
    public Shared shared(String connection)
    {
        return new Shared(ownName(connection), this.definition.connections().get(connection));
    }

    /** What the settings of a step that name an input are made of, by where they are, as {@link #taken} tells it. */
    public Map<String, List<Piece>> named(String step)
    {
        var apart = this.steps.get(step) instanceof ReadyStep.OfModule<?, ?> one ? one.declared().type().step().map(type -> type.made().apart()) : Optional.<Set<String>>empty();
        return References.named(this.definition.steps().get(step), apart.orElse(Set.of()));
    }

    /**
     * What a run is given, as values of the types that the steps ask for.
     *
     * @param written what someone typed for each input
     * @throws InvalidFlow with every input that has no value, or a wrong one
     */
    public Input read(Map<String, String> written)
    {
        List<Problem> problems = new ArrayList<>();
        var given = Input.empty();
        for (Asked asked : this.inputs.values())
        {
            var input = asked.input();
            var text = written.getOrDefault(input.key(), "");
            var value = text.isBlank() ? input.byDefault() : input.read(text);
            if (value.isPresent())
                given = given.and(input.key(), value.get());
            else
                problems.add(Problem.of(asked.step(), text.isBlank() ? "a run needs a value for " + input.key() : input.key() + " " + input.refusal(text)));
        }
        if (!problems.isEmpty())
            throw new InvalidFlow(problems);
        return given;
    }

    /** As its flow has it, for a connection that comes from there. */
    static String ownName(String connection)
    {
        return connection.replace(Changes.OUTSIDE, "");
    }
}
