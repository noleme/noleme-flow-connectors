package com.noleme.flow.connect.module.internal.check;


import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.internal.check.Catalogue.Declared;
import com.noleme.flow.connect.module.internal.check.CheckedFlow.Asked;
import com.noleme.flow.connect.module.internal.check.CheckedFlow.Result;
import com.noleme.flow.connect.module.internal.check.References.Argument;
import com.noleme.flow.connect.module.internal.core.CoreModule;
import com.noleme.flow.connect.module.internal.core.FlowInput;
import com.noleme.flow.connect.module.internal.settings.Settings;
import com.noleme.flow.connect.module.type.NodeType.Port;
import com.noleme.flow.connect.module.variable.RunContext;
import com.noleme.flow.connect.module.variable.VariableProvider;
import com.noleme.flow.io.input.Input;

import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Finds what is wrong with a flow, puts its steps in order, and gets them ready. {@link StepCheck} looks at each of them.
 */
public final class FlowCheck
{
    private FlowCheck() {}

    /**
     * What has a flow as a step.
     *
     * @param config filled: a reference that is left in it has no value yet
     * @param linked what each of its links gives before the run, in their order. Empty for one that is blank
     */
    private record User(ObjectNode config, List<Optional<Argument>> linked) {}

    /** Steps that use a flow in the same way are looked at once: with two of them at each level, there are 65,536 sixteen levels down. */
    private record Use(FlowDefinition flow, User user, List<String> within) {}

    /** Its references are checked with the default of each input, or else its example. Without any, they wait for a run. A variable has an example. */
    public static CheckedFlow of(FlowDefinition flow, Catalogue catalogue)
    {
        return of(flow, catalogue, List.of(), Optional.empty(), Optional.empty(), examples(catalogue), new HashMap<>());
    }

    /** For one run: its references are checked with what that is given. Only the variables that it uses are asked for their values. */
    public static CheckedFlow of(CheckedFlow flow, Catalogue catalogue, Input given, RunContext run)
    {
        var variables = examples(catalogue);
        flow.variables().forEach(name -> variables.put(name, valueOf(catalogue.variables().all().get(name), run)));
        return of(flow.definition(), catalogue, List.of(), Optional.empty(), Optional.of(given), variables, new HashMap<>());
    }

    /** A flow that is a type of step, by that type. */
    public static CheckedFlow of(String type, Catalogue catalogue)
    {
        return of(catalogue.flows().get(type), catalogue, List.of(type), Optional.empty(), Optional.empty(), examples(catalogue), new HashMap<>());
    }

    /**
     * The same flow, with the values that it is checked with, to look at one of its steps. A reference that waits for a run is a text
     * like another: the flow that the step is may have an input with the same key.
     */
    public static FlowDefinition filled(FlowDefinition flow, Catalogue catalogue)
    {
        var arguments = arguments(inputs(flow, catalogue, new ArrayList<>()), Optional.empty());
        arguments.replaceAll((key, argument) -> argument instanceof Argument.Awaited ? Argument.Known.of("${" + key + "}") : argument);
        arguments.putAll(examples(catalogue));
        return References.fill(flow, catalogue, arguments).flow();
    }

    private static Map<String, Argument> examples(Catalogue catalogue)
    {
        Map<String, Argument> examples = new HashMap<>();
        catalogue.variables().all().forEach((name, variable) -> examples.put(name, Argument.Known.of(variable.example())));
        return examples;
    }

    private static Argument valueOf(VariableProvider variable, RunContext run)
    {
        try {
            var value = variable.valueFor(run);
            if (value.isEmpty())
                return new Argument.Unknown("this run has no value for it. " + variable.description());
            if (value.get().getClass() != variable.example().getClass())
                return new Argument.Unknown("its value is a " + value.get().getClass().getSimpleName() + ", where its example is a " + variable.example().getClass().getSimpleName());
            return Argument.Known.of(value.get());
        }
        /* It may be the code of anyone */
        catch (RuntimeException e) {
            return new Argument.Unknown("its value can't be told: " + InvalidFlow.firstLine(e));
        }
    }

    /**
     * @param within the types of the flows that it is in, and its own: none of them can be a step of it
     * @param user the step that it is, if it is one
     * @param variables what each stands for, in this flow and in those that it uses
     */
    private static CheckedFlow of(FlowDefinition flow, Catalogue catalogue, List<String> within, Optional<User> user, Optional<Input> given, Map<String, Argument> variables, Map<Use, CheckedFlow> seen)
    {
        List<Problem> disagreements = new ArrayList<>();
        var inputs = inputs(flow, catalogue, disagreements);
        var arguments = arguments(inputs, user);
        given.ifPresent(values -> arguments.replaceAll((key, _) -> Argument.Known.of(values.get(key))));
        arguments.putAll(variables);
        var filled = References.fill(flow, catalogue, arguments);
        var around = new StepCheck.Around(catalogue, filled.flow(), flowsIn(filled.flow(), catalogue, within, arguments, variables, seen), within);
        List<Problem> problems = new ArrayList<>(filled.problems());
        Map<String, ReadyStep> ready = new HashMap<>();
        Map<String, Set<String>> follows = new LinkedHashMap<>();
        Set<String> connections = new LinkedHashSet<>();
        filled.flow().steps().forEach((name, step) -> {
            var outcome = StepCheck.of(name, References.plain(step), filled.open(name), around);
            outcome.ready().ifPresent(one -> ready.put(name, one));
            outcome.connection().ifPresent(connections::add);
            follows.put(name, outcome.follows());
            problems.addAll(outcome.problems());
        });
        connections.forEach(name -> catalogue.check(flow.connections().get(name)).forEach(problem -> problems.add(problem.ofConnection(CheckedFlow.ownName(name)))));

        var order = StepOrder.of(follows);
        order.loops().forEach(name -> problems.add(Problem.of(name, "follows itself")));
        SequencedMap<String, ReadyStep> steps = new LinkedHashMap<>();
        order.steps().stream().filter(ready::containsKey).forEach(name -> steps.put(name, ready.get(name)));

        var results = results(flow, steps, disagreements);
        problems.addAll(disagreements);
        List<Problem> awaited = new ArrayList<>(filled.awaited());
        around.flows().forEach((name, used) -> used.awaited().forEach(problem -> awaited.add(problem.inFlowOf(name))));
        return new CheckedFlow(flow, steps, inputs, results, filled.taken(), around.flows(), connections, List.copyOf(problems), List.copyOf(awaited));
    }

    /**
     * The flows that its steps are, with what each step changes in them, by the names of the steps.
     *
     * @param arguments what the inputs of this one stand for, which a step may be linked to
     */
    private static Map<String, CheckedFlow> flowsIn(FlowDefinition flow, Catalogue catalogue, List<String> within, Map<String, Argument> arguments, Map<String, Argument> variables, Map<Use, CheckedFlow> seen)
    {
        Map<String, CheckedFlow> flows = new LinkedHashMap<>();
        flow.steps().forEach((name, step) -> {
            var used = catalogue.flow(step);
            if (used.isEmpty() || within.contains(step.type()))
                return;
            var user = new User(step.config(), step.in().stream().map(in -> in.isBlank() ? Optional.<Argument>empty() : Optional.of(linked(in, flow, catalogue, arguments))).toList());
            var changed = Changes.in(used.get(), step.inside(), flow.connections());
            var use = new Use(changed, user, within);
            if (!seen.containsKey(use))
                seen.put(use, of(changed, catalogue, Stream.concat(within.stream(), Stream.of(step.type())).toList(), Optional.of(user), Optional.empty(), variables, seen));
            flows.put(name, seen.get(use));
        });
        return flows;
    }

    /**
     * What a link to a flow gives before the run: only an input has a value then.
     *
     * @param flow the one that has the link, and the inputs
     */
    private static Argument linked(String in, FlowDefinition flow, Catalogue catalogue, Map<String, Argument> arguments)
    {
        return Optional.ofNullable(flow.steps().get(Link.stepOf(in)))
            .flatMap(step -> input(step, catalogue))
            .map(input -> arguments.get(input.key()))
            .orElseGet(() -> new Argument.Unknown("it is linked to " + in + ", whose value is only known during the run, and settings are read before it. Link it to an input, or write it in the step"))
        ;
    }

    private static Optional<FlowInput> input(FlowDefinition.Step step, Catalogue catalogue)
    {
        return catalogue.declared(step).orElse(null) instanceof Declared<?, ?> declared && declared.read(References.plain(step.config())) instanceof Settings.Read<?>(FlowInput input)
            ? Optional.of(input)
            : Optional.empty()
        ;
    }

    /** Several steps can ask for the same input: a run gives it once. */
    private static SequencedMap<String, Asked> inputs(FlowDefinition flow, Catalogue catalogue, List<Problem> problems)
    {
        SequencedMap<String, Asked> inputs = new LinkedHashMap<>();
        flow.steps().forEach((name, step) -> input(step, catalogue).ifPresent(input -> {
            if (catalogue.variables().all().containsKey(input.key()))
                problems.add(new Problem(Optional.of(name), Optional.of("key"), "is " + input.key() + ", which is a variable: give this input another name"));
            var former = inputs.putIfAbsent(input.key(), new Asked(name, input));
            if (former != null && !former.input().equals(input))
                problems.add(Problem.of(name, "asks for the input " + input.key() + ", which " + former.step() + " already asks for with other settings"));
        }));
        return inputs;
    }

    /** What each input stands for in the settings, before any run. The links of the user are in the order of the inputs. */
    private static Map<String, Argument> arguments(SequencedMap<String, Asked> inputs, Optional<User> user)
    {
        Map<String, Argument> arguments = new HashMap<>();
        var linked = user.map(User::linked).orElse(List.of()).iterator();
        inputs.forEach((key, asked) -> arguments.put(key, (linked.hasNext() ? linked.next() : Optional.<Argument>empty()).orElseGet(() -> argument(asked.input(), user))));
        return arguments;
    }

    private static Argument argument(FlowInput input, Optional<User> user)
    {
        var config = user.map(User::config);
        if (config.flatMap(input::writtenIn).filter(References::isOpen).isPresent())
            return new Argument.Awaited();
        return config.map(References::plain).flatMap(input::writtenIn).<Object>flatMap(input::read).or(input::byDefault).or(input::example)
            .<Argument>map(Argument.Known::of)
            .orElseGet(Argument.Awaited::new)
        ;
    }

    private static SequencedMap<String, Result> results(FlowDefinition flow, Map<String, ReadyStep> steps, List<Problem> problems)
    {
        SequencedMap<String, Result> results = new LinkedHashMap<>();
        for (String name : flow.steps().keySet())
        {
            if (!(steps.get(name) instanceof ReadyStep.OfModule<?, ?> step && step.settings() instanceof CoreModule.Result result) || step.links().isEmpty())
                continue;
            var former = results.putIfAbsent(result.name(), new Result(name, switch (result) {
                case CoreModule.Collect _ -> step.links().getFirst();
                /* What is gathered is the step's own */
                case CoreModule.CollectAll _ -> new Link(name, new Port("value", Collection.class));
            }));
            if (former != null)
                problems.add(new Problem(Optional.of(name), Optional.of("name"), "is already used by the result " + former.step() + ": a run would only keep one of them"));
        }
        return results;
    }
}
