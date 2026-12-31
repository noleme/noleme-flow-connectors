package com.noleme.flow.connect.module.internal.code;

import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.internal.check.CheckedFlow;
import com.noleme.flow.connect.module.internal.check.CheckedFlow.Shared;
import com.noleme.flow.connect.module.internal.check.Link;
import com.noleme.flow.connect.module.internal.check.ReadyStep;
import com.noleme.flow.connect.module.internal.code.Conversions.Expression;
import com.noleme.flow.connect.module.internal.code.Given.Output;
import com.noleme.flow.connect.module.internal.code.JavaTypes.Written;
import com.noleme.flow.connect.module.internal.code.Method.Kept;
import com.noleme.flow.connect.module.internal.code.Method.Part;
import com.noleme.flow.connect.module.internal.code.Parts.Place;
import com.noleme.flow.connect.module.internal.core.CoreModule;
import com.noleme.flow.connect.module.internal.core.FlowInput;
import com.noleme.flow.connect.module.internal.step.Arguments;
import com.noleme.flow.connect.module.internal.step.StepClass;
import com.noleme.flow.connect.module.item.Failed;
import com.noleme.flow.io.output.Recipient;
import com.noleme.flow.node.Node;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Writes the method that makes the nodes of a flow: calls that follow each other, with a variable for what is used more than once, and for what is
 * a result.
 * <p>
 * A step is {@code new} and its class, with its settings as arguments: nothing here is about a module, but for {@code flow}, whose steps are what
 * noleme-flow does itself. A step that is a flow is a call of the method of that one.
 */
final class MethodWriter
{
    private final JavaWriter file;
    private final CheckedFlow flow;
    /* Without the steps that are only written as comments */
    private final CheckedFlow usable;
    private final Set<String> linked;
    private final boolean isStep;
    private final Conversions conversions;
    /* A lambda can't have the name of a variable either */
    private final Names names = new Names(List.of("args", "secrets", "results", "output", "value", "condition"));
    private final Names components = new Names(Names.OF_OBJECTS);
    private final SequencedMap<Shared, String> connections = new LinkedHashMap<>();
    /* Those that only steps in comments use have a name too */
    private final Map<Shared, String> clients = new HashMap<>();
    private final SequencedMap<String, String> inputs = new LinkedHashMap<>();
    private final SequencedMap<String, String> variables = new LinkedHashMap<>();
    /* Those of the steps that are flows, by the names of the steps */
    private final Map<String, Method> methods = new HashMap<>();
    private final Map<String, Given> given = new HashMap<>();
    /* Those of the error branches, as they are linked: price.refused */
    private final Map<String, Given> failures = new HashMap<>();
    private final List<Kept> kept = new ArrayList<>();
    private final List<String> before = new ArrayList<>();
    private final List<Problem> problems = new ArrayList<>();

    private static final String LEFT_OUT = """
        // These steps only work in the application that this code was exported from,
        // so they are commented out. To have them here, either:
        // - write your own code that does the same,
        // - or, if a library has them, add it to your project, then uncomment and import them.""";
    private static final Given UNWRITTEN = new Given(Chain.of(""), new LinkedHashMap<>());

    /**
     * @param linked the inputs that are nodes, by key, for a flow that is a step. The others are values
     */
    MethodWriter(JavaWriter file, CheckedFlow flow, Set<String> linked, boolean isStep)
    {
        this.file = file;
        this.flow = flow;
        this.usable = file.usable(flow);
        this.linked = linked;
        this.isStep = isStep;
        this.conversions = new Conversions(file.types());
    }

    /** @param record that of the nodes that it returns: it is only asked for if there is one */
    Method write(String name, String record)
    {
        /* The one that main has */
        if (this.flow.variables().stream().anyMatch(this.file::isOfNow))
            this.names.of(JavaWriter.NOW, "");
        this.flow.allConnections().forEach(one -> this.clients.computeIfAbsent(one.shared(), shared -> this.names.of(shared.name(), "Client")));
        this.usable.allConnections().forEach(one -> this.connections.put(one.shared(), this.clients.get(one.shared())));
        this.flow.inputs().keySet().forEach(key -> this.inputs.put(key, this.names.of(key, "Input")));
        this.flow.variables().forEach(variable -> this.variables.put(variable, this.names.of(variable, "Variable")));
        this.usable.steps().forEach((step, ready) -> {
            if (ready instanceof ReadyStep.OfFlow used)
                this.methods.put(step, this.file.methodOf(used.type(), used.flow(), used.linked().keySet().stream().filter(key -> !this.isValue(used.linked().get(key))).collect(Collectors.toSet())));
        });
        var parts = Parts.of(this.usable, this::isValue, this.methods);
        var ends = new HashSet<Place>();
        parts.forEach(places -> this.endOf(places).ifPresent(ends::add));
        this.flow.steps().forEach((step, ready) -> {
            if (this.isLeftOut(step))
            {
                this.writeLeftOut(step, ready);
                return;
            }
            /* For those that follow it to be looked at too, if it can't be written */
            this.given.put(step, UNWRITTEN);
            try {
                this.write(step, this.usable.steps().get(step), ends);
            }
            catch (IllegalArgumentException e) {
                this.problems.add(Problem.of(step, InvalidFlow.firstLine(e)));
            }
        });
        /* As in the file, rather than in the order in which they are made */
        var written = List.copyOf(this.flow.definition().steps().keySet());
        this.kept.sort(Comparator.comparingInt(one -> written.indexOf(one.step())));
        this.problems.sort(Comparator.comparingInt(one -> written.indexOf(one.step().orElseThrow())));

        var several = this.isStep ? Optional.of(record).filter(_ -> this.kept.size() > 1).map(this.file.types()::own) : Optional.of(record);
        var text = new StringBuilder();
        try {
            text.append(this.text(name, several));
        }
        catch (IllegalArgumentException e) {
            this.problems.add(Problem.ofFlow(InvalidFlow.firstLine(e)));
        }
        return new Method(name, this.connections, this.inputs, this.variables, this.linked, this.outputs(), parts.stream().map(this::part).toList(), this.kept, several, text.toString(), this.problems);
    }

    /** Whether it is an input that this flow has as a value, which another flow can be given as it is. */
    private boolean isValue(Link link)
    {
        return this.flow.steps().get(link.step()) instanceof ReadyStep.OfModule<?, ?> step && step.settings() instanceof FlowInput input && !this.linked.contains(input.key());
    }

    /** What a run has to be given of a part without a result: the last of its steps that has a node. None if a result, or the caller, has one. */
    private Optional<Place> endOf(List<Place> places)
    {
        var steps = places.stream().map(place -> this.flow.steps().get(place.step())).toList();
        if (steps.stream().anyMatch(MethodWriter::isResult) || !this.linkedIn(places).isEmpty() || steps.stream().allMatch(step -> inputOf(step).isPresent()))
            return Optional.empty();
        return places.reversed().stream()
            .filter(place -> !this.methods.containsKey(place.step()) || this.methods.get(place.step()).parts().get(place.part()).access().isPresent())
            .findFirst()
        ;
    }

    private static boolean isResult(ReadyStep ready)
    {
        return ready instanceof ReadyStep.OfModule<?, ?> step && step.settings() instanceof CoreModule.Result;
    }

    private static Optional<FlowInput> inputOf(ReadyStep ready)
    {
        return ready instanceof ReadyStep.OfModule<?, ?> step && step.settings() instanceof FlowInput input ? Optional.of(input) : Optional.empty();
    }

    private Set<String> linkedIn(List<Place> places)
    {
        return places.stream().flatMap(place -> inputOf(this.flow.steps().get(place.step())).stream()).map(FlowInput::key).filter(this.linked::contains).collect(Collectors.toSet());
    }

    /** What the one that calls this method knows of a part. */
    private Part part(List<Place> places)
    {
        var steps = places.stream().map(Place::step).collect(Collectors.toSet());
        var results = new LinkedHashSet<String>();
        this.usable.results().forEach((name, result) -> {
            if (steps.contains(result.step()))
                results.add(name);
        });
        var node = this.kept.stream().filter(one -> one.end().map(places::contains).orElseGet(() -> steps.contains(one.step()))).findFirst();
        return new Part(this.linkedIn(places), results, node.map(this::access));
    }

    private String access(Kept one)
    {
        return this.kept.size() == 1 ? "" : "." + one.component() + "()";
    }

    private SequencedMap<String, Output> outputs()
    {
        var outputs = new LinkedHashMap<String, Output>();
        this.usable.results().forEach((name, result) -> this.kept.stream()
            .filter(one -> one.step().equals(result.step()))
            .forEach(one -> outputs.put(name, new Output(this.typeOf(result.step()), this.access(one)))));
        return outputs;
    }

    /** That of the values of a result. */
    private Written typeOf(String result)
    {
        var step = (ReadyStep.OfModule<?, ?>) this.flow.steps().get(result);
        var from = this.source(step.links().getFirst(), false).type();
        return step.settings() instanceof CoreModule.CollectAll ? this.file.types().generic(Collection.class, List.of(from)) : from;
    }

    private void write(String name, ReadyStep ready, Set<Place> ends)
    {
        switch (ready) {
            case ReadyStep.OfFlow used -> this.writeFlow(name, used, ends);
            case ReadyStep.OfModule<?, ?> step -> {
                switch (step.settings()) {
                    case FlowInput input -> this.writeInput(name, input);
                    case CoreModule.Collect result -> this.collect(name, result.name(), this.source(step.links().getFirst(), false).chain());
                    case CoreModule.CollectAll result -> this.collect(name, result.name(), this.source(step.links().getFirst(), false).chain().then(".accumulate()"));
                    default -> {
                        var made = this.made(name, step);
                        this.keep(name, made, ends, _ -> made.access());
                        if (hasBranches(step))
                            this.writeBranches(name, step);
                    }
                }
            }
        }
    }

    private static boolean hasBranches(ReadyStep ready)
    {
        return ready instanceof ReadyStep.OfModule<?, ?> step && !step.step().onError().isEmpty();
    }

    /** Each has a variable, and so does the step: they have to come right after it, and {@code nonFatal} after them. */
    private void writeBranches(String name, ReadyStep.OfModule<?, ?> step)
    {
        var node = this.given.get(name).chain().write();
        var failed = this.file.types().of(Failed.class);
        var named = this.namedInputs(name);
        var values = new JavaValues(this.file.types(), named);
        step.step().onError().forEach((branch, takes) -> {
            var condition = Optional.ofNullable(step.conditions().get(branch)).map(link -> this.source(link, false).chain().write() + ", " + this.file.types().name(Boolean.class) + ".TRUE::equals")
                .or(() -> takes.type().map(type -> failed.text() + ".ofType(" + values.of(type, String.class, "onError." + branch + ".type") + ")"))
                .or(() -> takes.matching().map(text -> failed.text() + ".matching(" + values.of(text, String.class, "onError." + branch + ".matching") + ")"))
                .orElse("");
            var variable = this.names.of(branch, "Of" + Names.ofClass(name));
            this.say(name, "var " + variable + " = " + node + ".failures(" + condition + ").pipe(" + failed.text() + "::of);");
            this.failures.put(name + "." + branch, new Given(Chain.of(variable), new TreeMap<>(Map.of(branch, new Output(failed, "")))));
        });
        if (step.step().nonFatal().orElse(false))
            this.say(name, node + ".nonFatal();");
    }

    private boolean isLeftOut(String step)
    {
        return !this.usable.steps().containsKey(step);
    }

    /** As a comment, for who reads the class to see what was there. One that can't be written is only named. */
    private void writeLeftOut(String name, ReadyStep ready)
    {
        try {
            if (isResult(ready))
                this.say(name, "var " + this.names.of(name, "Result") + " = " + this.source(ready.links().getFirst(), false).chain().then(".collect()").write() + ";");
            else if (ready instanceof ReadyStep.OfModule<?, ?>)
                this.write(name, ready, Set.of());
            else
                this.name(name, ready);
        }
        catch (IllegalArgumentException _) {
            this.name(name, ready);
        }
    }

    private void name(String name, ReadyStep ready)
    {
        var type = switch (ready) {
            case ReadyStep.OfFlow used -> used.type();
            case ReadyStep.OfModule<?, ?> step -> step.step().type();
        };
        var variable = this.names.of(name, "Node");
        this.given.put(name, new Given(Chain.of(variable), new LinkedHashMap<>()));
        this.say(name, variable + ": " + type);
    }

    /** Adds what makes a step to the method. */
    private void say(String step, String text)
    {
        if (!this.isLeftOut(step))
        {
            this.before.add(text);
            return;
        }
        if (!this.before.contains(LEFT_OUT))
            this.before.add(LEFT_OUT);
        this.before.add(text.lines().map(line -> ("// " + line).stripTrailing()).collect(Collectors.joining("\n")));
    }

    /** One that is only named in settings, or given to another flow, needs no node. */
    private void writeInput(String name, FlowInput input)
    {
        var variable = Chain.of(this.inputs.get(input.key()));
        var type = this.conversions.typeOf(input);
        if (this.linked.contains(input.key()))
            this.given.put(name, Given.value(variable, type));
        else if (!this.usesOf(name).isEmpty())
            this.keep(name, Given.value(Chain.of(this.file.types().name(Flow.class) + ".from(() -> " + variable.start() + ")"), type), Set.of(), _ -> "");
    }

    private void writeFlow(String name, ReadyStep.OfFlow used, Set<Place> ends)
    {
        var method = this.methods.get(name);
        method.problems().forEach(problem -> this.problems.add(problem.inFlowOf(name)));
        this.flow.taken().get(name).stream().filter(taken -> taken.setting().startsWith("inside.")).findFirst().ifPresent(taken -> {
            throw new IllegalArgumentException("changes " + used.type() + " with ${" + taken.key() + "}, which can't be written in Java yet");
        });

        var arguments = new ArrayList<String>();
        method.connections().keySet().forEach(shared -> arguments.add(this.connections.get(shared)));
        var named = this.namedInputs(name);
        var values = new JavaValues(this.file.types(), named);
        used.flow().inputs().forEach((key, asked) -> arguments.add(this.argument(used, asked.input(), values)));
        named.requireAllWritten();
        method.variables().keySet().forEach(variable -> arguments.add(this.variables.get(variable)));
        if (!method.problems().isEmpty())
            return;
        var made = new Given(Chain.of(method.name() + "(" + String.join(", ", arguments) + ")"), method.outputs());
        this.keep(name, made, ends, end -> method.parts().get(end.part()).access().orElseThrow());
    }

    /** What the method of another flow is given for one of its inputs. */
    private String argument(ReadyStep.OfFlow used, FlowInput input, JavaValues values)
    {
        var link = used.linked().get(input.key());
        if (link == null)
            return values.ofAny(used.given().get(input.key()), Conversions.settingOf(input), input.key());
        if (!this.isValue(link))
            return this.conversions.ofNode(this.source(link, false), input).write();
        return this.conversions.ofValue(this.expressions().get(inputOf(this.flow.steps().get(link.step())).orElseThrow().key()), input);
    }

    /** What has the value of each input and of each variable, by key. */
    private Map<String, Expression> expressions()
    {
        Map<String, Expression> expressions = new HashMap<>();
        this.inputs.forEach((key, name) -> expressions.put(key, new Expression(name, this.conversions.typeOf(this.flow.inputs().get(key).input()))));
        this.variables.forEach((variable, name) -> expressions.put(variable, new Expression(name, this.conversions.typeOf(this.file.variable(variable)))));
        return expressions;
    }

    private NamedInputs namedInputs(String step)
    {
        return new NamedInputs(this.flow.named(step), this.expressions(), this.conversions);
    }

    private Given made(String name, ReadyStep.OfModule<?, ?> step)
    {
        var types = this.file.types();
        var named = this.namedInputs(name);
        var values = new JavaValues(types, named);
        boolean isNonFatal = step.step().nonFatal().orElse(false);
        var from = step.links().stream().map(link -> this.source(link, isNonFatal)).toList();
        var shape = step.declared().type().step();
        var made = shape.isPresent()
            ? new Calls(types).of(shape.get(), values.make(shape.get().made(), (Arguments) step.settings(), "", () -> this.clientOf(step)), from)
            : new CoreCalls(types, values).of(step.step().type(), step.settings(), from)
        ;
        if (step.step().maxParallelism().isPresent())
            made = made.with(".setMaxParallelism(" + step.step().maxParallelism().get() + ")");
        for (var one : step.wrappings())
            made = made.with(".with(" + values.make(one.type().made(), one.settings(), "with." + one.name() + ".", () -> "null") + ")");
        named.requireAllWritten();
        return isNonFatal && !hasBranches(step) ? made.with(".nonFatal()") : made;
    }

    private String clientOf(ReadyStep.OfModule<?, ?> step)
    {
        return step.connection()
            .map(name -> this.clients.get(this.flow.shared(name)))
            .orElseThrow(() -> new IllegalArgumentException("needs a " + step.declared().module().needs().getSimpleName() + " that isn't a connection, which can't be written in Java yet"))
        ;
    }

    private Source source(Link link, boolean isNonFatal)
    {
        var step = this.failures.getOrDefault(link.step() + "." + link.output().name(), this.given.get(link.step()));
        var output = step.outputs().get(link.output().name());
        if (output == null)
            return new Source(step.chain(), JavaTypes.OBJECT, isNonFatal);
        return new Source(output.access().isEmpty() ? step.chain() : step.chain().with(output.access()), output.type(), isNonFatal);
    }

    private void collect(String step, String name, Chain from)
    {
        var type = this.typeOf(step).text();
        var made = this.isStep ? from : from.then(".collect()");
        this.kept.add(new Kept(step, this.components.of(name, "Result"), this.file.types().name(this.isStep ? FlowOut.class : Recipient.class) + "<" + type + ">", made, Optional.empty()));
    }

    /**
     * What is used once goes on from where it is made, and the rest has a variable.
     *
     * @param ends what a run has to be given a node of
     * @param access what gets it from the step
     */
    private void keep(String name, Given made, Set<Place> ends, Function<Place, String> access)
    {
        var uses = this.usesOf(name);
        var own = ends.stream().filter(end -> end.step().equals(name)).sorted(Comparator.comparingInt(Place::part)).toList();
        if (own.isEmpty() && uses.isEmpty())
        {
            this.say(name, made.chain().write() + ";");
            return;
        }
        if (own.isEmpty() && !hasBranches(this.flow.steps().get(name)) && uses.size() == 1 && (uses.getFirst() || made.chain().calls().isEmpty()))
        {
            this.given.put(name, made);
            return;
        }
        var variable = this.names.of(name, "Node");
        this.say(name, "var " + variable + " = " + made.chain().write() + ";");
        this.given.put(name, made.in(variable));
        own.forEach(end -> this.kept.add(new Kept(name, this.components.of(name, "Node"), this.file.types().name(Node.class), Chain.of(variable + access.apply(end)), Optional.of(end))));
    }

    /** For each step that takes a node of it, whether it goes on from it: it may also be an argument, or in a comment. */
    private List<Boolean> usesOf(String name)
    {
        return this.flow.steps().entrySet().stream().flatMap(one -> switch (one.getValue()) {
            case ReadyStep.OfModule<?, ?> step -> IntStream.range(0, step.needs().size())
                .filter(i -> step.needs().get(i).step().equals(name))
                .mapToObj(i -> i == 0 && !takesRecord(step) && this.isLeftOut(one.getKey()) == this.isLeftOut(name));
            case ReadyStep.OfFlow used -> used.linked().values().stream().filter(link -> link.step().equals(name) && !this.isValue(link)).map(_ -> false);
        }).toList();
    }

    private static boolean takesRecord(ReadyStep.OfModule<?, ?> step)
    {
        return step.declared().type().step().filter(one -> !one.in().isEmpty() && StepClass.isRecordOfNodes(StepClass.raw(one.in().getFirst()))).isPresent();
    }

    private String text(String name, Optional<String> record)
    {
        var parameters = Stream.of(
            this.connections.entrySet().stream().map(one -> this.file.types().name(this.file.moduleOf(one.getKey()).needs()) + " " + one.getValue()),
            this.inputs.entrySet().stream().map(one -> this.parameter(one.getKey()) + " " + one.getValue()),
            this.variables.entrySet().stream().map(one -> this.conversions.typeOf(this.file.variable(one.getKey())).text() + " " + one.getValue())
        ).flatMap(some -> some).collect(Collectors.joining(", "));
        var returned = record.orElseGet(() -> this.kept.isEmpty() ? "void" : this.kept.getFirst().type());
        var description = JavaWriter.comment(this.isStep ? this.flow.definition().description() : Optional.empty());
        return description + (this.isStep ? "private" : "public") + " static " + returned + " " + name + "(" + parameters + ")\n{\n" + JavaValues.indented(this.body(record)) + "\n}\n";
    }

    private String parameter(String input)
    {
        var type = this.conversions.typeOf(this.flow.inputs().get(input).input()).text();
        return this.linked.contains(input) ? this.file.types().name(FlowOut.class) + "<" + type + ">" : type;
    }

    private String body(Optional<String> record)
    {
        /* What has several lines is easier to tell from what follows */
        var made = this.before.stream().map(line -> line + (line.contains("\n") ? "\n\n" : "\n")).collect(Collectors.joining()).stripTrailing();
        if (this.kept.isEmpty())
            return made;
        var results = new ArrayList<String>();
        var returned = new ArrayList<String>();
        for (var one : this.kept)
        {
            if (record.isEmpty() || one.node().calls().isEmpty())
            {
                returned.add(one.node().write());
                continue;
            }
            /* That of the step can be a variable already, and is told apart from its result */
            var variable = this.names.of(one.component() + (this.isStep || one.component().endsWith("Result") ? "" : "-result"), "Node");
            results.add("var " + variable + " = " + one.node().write() + ";");
            returned.add(variable);
        }
        var values = String.join(", ", returned);
        return Stream.of(made, String.join("\n", results), "return " + record.map(type -> "new " + type + "(" + values + ")").orElse(values) + ";")
            .filter(lines -> !lines.isEmpty())
            .collect(Collectors.joining("\n\n"))
        ;
    }
}
