package com.noleme.flow.connect.module.internal.check;

import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.internal.check.Catalogue.Declared;
import com.noleme.flow.connect.module.internal.core.CoreModule;
import com.noleme.flow.connect.module.internal.settings.Settings;
import com.noleme.flow.connect.module.item.Failed;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.type.NodeType.Port;
import com.noleme.flow.connect.module.type.WrapperType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Stream;

/**
 * Finds what is wrong with one step, and gets it ready.
 */
final class StepCheck
{
    private final String name;
    private final FlowDefinition.Step step;
    private final Set<String> open;
    private final Around around;
    private final List<Problem> problems = new ArrayList<>();
    private final Set<String> follows = new LinkedHashSet<>();
    private Optional<String> used = Optional.empty();

    /* A dot is for its outputs, and noleme-flow uses # and / in the path of a node */
    private static final Pattern NAME = Pattern.compile("[\\w-]+");
    private static final Pattern CLASS = Pattern.compile("[\\w$.]+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final String NAMED = "a name is made of letters, digits, - and _";

    private StepCheck(String name, FlowDefinition.Step step, Set<String> open, Around around)
    {
        this.name = name;
        this.step = step;
        this.open = open;
        this.around = around;
    }

    /**
     * @param step with its settings as they are read: see {@link References#plain}
     * @param open its settings that have no value: see {@link References.Filled#open}
     */
    static Outcome of(String name, FlowDefinition.Step step, Set<String> open, Around around)
    {
        var check = new StepCheck(name, step, open, around);
        var ready = check.check();
        return new Outcome(ready, check.used, check.follows, check.problems.stream().filter(problem -> problem.setting().stream().noneMatch(check::isOpen)).toList());
    }

    /** Whether it has no value, or something in it hasn't. */
    private boolean isOpen(String setting)
    {
        return this.open.stream().anyMatch(one -> one.equals(setting) || one.startsWith(setting + ".") || one.startsWith(setting + "["));
    }

    private Optional<ReadyStep> check()
    {
        if (!NAME.matcher(this.name).matches())
            this.tell(NAMED);
        var ports = this.around.portsOf(this.name, this.step);
        if (ports.isEmpty())
            this.tell(this.step.type() == null ? "has no type" : (this.around.within().contains(this.step.type()) ? "a flow can't be a step of itself: " : "there is no type ") + this.step.type());

        var flow = this.around.flowOf(this.name);
        var links = this.links(ports, flow.isPresent());
        if (flow.isPresent())
            return Optional.of(this.checkFlow(flow.get(), links));
        return this.around.catalogue().declared(this.step).flatMap(declared -> this.checkType(declared, List.copyOf(links.values())));
    }

    /**
     * What its inputs take, by their names.
     *
     * @param isFlow the input of a flow can have a value instead
     */
    private Map<String, Link> links(Optional<Ports> ports, boolean isFlow)
    {
        var inputs = ports.map(Ports::inputs).orElse(List.of());
        var in = this.step.in();
        Map<String, Link> links = new LinkedHashMap<>();
        for (int i = 0; i < Math.max(in.size(), inputs.size()); i++)
        {
            var input = i < inputs.size() ? Optional.of(inputs.get(i)) : Optional.<Port>empty();
            var from = i < in.size() ? in.get(i) : "";
            var key = input.map(Port::name).orElse("");
            if (!from.isBlank())
                this.link(from, input).ifPresent(link -> links.put(key, link));
            else if (!isFlow && input.isPresent())
                this.tell("its input " + key + " isn't linked");
        }
        if (in.size() > inputs.size() && ports.isPresent())
            this.tell(this.step.type() + " takes " + (inputs.isEmpty() ? "nothing" : names(inputs)) + ", but got " + in);
        return links;
    }

    /** @param in a step, or one of its outputs, as in {@code opened.content} */
    private Optional<Link> link(String in, Optional<Port> input)
    {
        int dot = in.indexOf('.');
        var from = Link.stepOf(in);
        var other = this.around.flow().steps().get(from);
        if (other == null)
        {
            this.tell("there is no step " + from);
            return Optional.empty();
        }
        this.follows.add(from);
        var ports = this.around.portsOf(from, other);
        if (ports.isEmpty())
            return Optional.empty(); /* told by that step */

        var outputs = ports.get().outputs();
        var branches = other.onError().keySet().stream().map(branch -> new Port(branch, Failed.class));
        var output = dot < 0
            ? outputs.stream().filter(_ -> outputs.size() == 1).findFirst()
            : Stream.concat(outputs.stream(), branches).filter(port -> port.name().equals(in.substring(dot + 1))).findFirst()
        ;
        if (output.isEmpty())
        {
            this.tell(from + " gives " + (outputs.isEmpty() ? "nothing" : names(outputs) + (dot < 0 ? ": which one?" : ", not " + in)));
            return Optional.empty();
        }
        if (input.isPresent() && !input.get().accepts(output.get()))
            this.tell(in + " gives " + output.get().type().getSimpleName() + ", but its input " + input.get().name() + " takes " + input.get().type().getSimpleName());
        return Optional.of(new Link(from, output.get()));
    }

    private <R, C extends Record> Optional<ReadyStep> checkType(Declared<R, C> declared, List<Link> links)
    {
        var type = declared.type();
        var connection = this.connection(declared);
        var options = type.kind().options();
        if (this.step.maxParallelism().isPresent() && !options.contains("maxParallelism"))
            this.tell("maxParallelism is for a stream, and " + this.step.type() + " doesn't start one");
        if (this.step.nonFatal().orElse(false) && !options.contains("nonFatal"))
            this.tell("nonFatal can't be used on " + this.step.type() + ", which is of the kind " + type.kind());
        if (!this.step.with().isEmpty() && !options.contains("with"))
            this.tell("with can't be used on " + this.step.type() + ", which is of the kind " + type.kind());
        if (!this.step.inside().isEmpty())
            this.tell("inside is for a flow, and " + this.step.type() + " isn't one");
        if (!this.step.onError().isEmpty() && !options.contains("onError"))
            this.tell("onError can't be used on " + this.step.type() + ", which is of the kind " + type.kind());
        var conditions = this.branches(type.outputs());
        var wrappings = this.wrappings();
        return this.read(declared.read(this.step.config()), "").map(settings -> new ReadyStep.OfModule<>(this.step, declared, settings, links, connection, wrappings, conditions));
    }

    /** The one that the step names, or the only one there is. Without any, the application may give its own. */
    private Optional<String> connection(Declared<?, ?> declared)
    {
        var type = declared.module().name().inFiles();
        if (!declared.takesConnection())
        {
            this.step.connection().ifPresent(_ -> this.tell(this.step.type() + " takes no connection"));
            return Optional.empty();
        }
        var all = this.around.flow().connections();
        var found = this.step.connection().map(List::of).orElseGet(() -> all.entrySet().stream()
            .filter(one -> type.equals(one.getValue().type()) && !one.getKey().startsWith(Changes.OUTSIDE))
            .map(Map.Entry::getKey)
            .toList()
        );
        if (found.isEmpty())
            return Optional.empty();

        var name = found.getFirst();
        var connection = all.get(name);
        if (found.size() > 1)
            this.tell("there are several connections of the type " + type + ": " + found + ". Which one?");
        else if (connection == null)
            this.tell("there is no connection " + CheckedFlow.ownName(name));
        else if (!type.equals(connection.type()))
            this.tell("the connection " + CheckedFlow.ownName(name) + " is of the type " + connection.type() + ", and " + this.step.type() + " takes one of the type " + type);
        else
            this.used = Optional.of(name);
        return Optional.of(name);
    }

    private List<ReadyStep.Wrapping> wrappings()
    {
        var all = this.around.catalogue().wrappers();
        this.step.with().keySet().stream().filter(wrapper -> !all.containsKey(wrapper)).forEach(wrapper -> this.tell("with." + wrapper, "isn't one of " + all.keySet()));
        return all.entrySet().stream()
            .filter(one -> this.step.with().containsKey(one.getKey()))
            .flatMap(one -> this.wrapping(one.getKey(), one.getValue()).stream())
            .toList()
        ;
    }

    private Optional<ReadyStep.Wrapping> wrapping(String wrapper, WrapperType type)
    {
        return this.read(type.made().read(None.class, this.step.with().get(wrapper)), "with." + wrapper).map(settings -> new ReadyStep.Wrapping(wrapper, type, settings));
    }

    /** @param path where they are in the step, when they aren't its {@code config} */
    private <C extends Record> Optional<C> read(Settings<C> read, String path)
    {
        return switch (read) {
            case Settings.Read<C>(var settings) -> Optional.of(settings);
            case Settings.Refused<C>(var refused) -> {
                refused.stream()
                    .map(problem -> path.isEmpty() ? problem : problem.under(path))
                    /* The settings as a whole, when one of them has no value */
                    .filter(problem -> problem.setting().isPresent() || this.open.isEmpty())
                    .forEach(problem -> this.problems.add(problem.in(this.name)))
                ;
                yield Optional.empty();
            }
        };
    }

    /** What its error branches depend on, by the names of those that do. */
    private Map<String, Link> branches(List<Port> outputs)
    {
        Map<String, Link> conditions = new LinkedHashMap<>();
        var last = Optional.<String>empty();
        for (var one : this.step.onError().entrySet())
        {
            var name = one.getKey();
            var path = "onError." + name;
            var type = one.getValue().type();
            var matching = one.getValue().matching();
            var condition = one.getValue().condition();
            if (!NAME.matcher(name).matches())
                this.tell(path, NAMED);
            if (names(outputs).contains(name))
                this.tell(path, "is already what " + this.step.type() + " gives. It needs another name");
            if (last.isPresent())
                this.tell(path, "never takes anything: " + last.get() + ", which comes before it, takes all the failures");
            long given = Stream.of(type, matching, condition).filter(Optional::isPresent).count();
            if (given > 1)
                this.tell(path, "takes only one of type, matching and if");
            if (given == 0)
                last = Optional.of(name);
            type.filter(CLASS.asMatchPredicate().negate()).ifPresent(_ -> this.tell(path + ".type", "isn't the name of an exception, such as ConnectException"));
            matching.flatMap(StepCheck::problemOf).ifPresent(problem -> this.tell(path + ".matching", problem));
            condition.filter(from -> !from.isBlank()).ifPresentOrElse(
                from -> this.link(from, Optional.of(new Port(path + ".if", Boolean.class))).ifPresent(link -> conditions.put(name, link)),
                () -> condition.ifPresent(_ -> this.tell(path + ".if", "isn't linked"))
            );
            if (this.around.flow().steps().values().stream().noneMatch(step -> step.in().contains(this.name + "." + name)))
                this.tell(path, "isn't followed by any step, so its failures would be lost. To only have them in the log, use nonFatal");
        }
        return conditions;
    }

    private static Optional<String> problemOf(String matching)
    {
        if (matching.isBlank())
            return Optional.of("has no text to find");
        try {
            Pattern.compile(matching);
            return Optional.empty();
        }
        catch (PatternSyntaxException e) {
            return Optional.of("isn't a regular expression: " + e.getDescription());
        }
    }

    private ReadyStep checkFlow(CheckedFlow flow, Map<String, Link> links)
    {
        if (this.step.connection().isPresent())
            this.tell(this.step.type() + " takes no connection: its steps have their own");
        if (this.step.maxParallelism().isPresent())
            this.tell("maxParallelism is for a stream, and " + this.step.type() + " is a flow");
        if (this.step.nonFatal().orElse(false))
            this.tell("nonFatal can't be used on " + this.step.type() + ", which is a flow");
        if (!this.step.with().isEmpty())
            this.tell("with can't be used on " + this.step.type() + ", which is a flow");
        if (!this.step.onError().isEmpty())
            this.tell("onError can't be used on " + this.step.type() + ", which is a flow");
        flow.problems().forEach(this::tellInside);
        this.step.inside().keySet().forEach(changed -> this.checkChange(changed, flow));
        return new ReadyStep.OfFlow(this.step.type(), flow, links, this.given(flow, links));
    }

    /** What is wrong with a step that this one changes is told as one of the settings of the change. */
    private void tellInside(Problem problem)
    {
        var changed = problem.step().filter(this.step.inside()::containsKey);
        this.problems.add(changed.isPresent() ? problem.under("inside." + changed.get()).in(this.name) : problem.inFlowOf(this.name));
    }

    private void checkChange(String changed, CheckedFlow flow)
    {
        var step = flow.definition().steps().get(changed);
        if (step == null)
            this.tell("inside." + changed, "changes a step that " + this.step.type() + " doesn't have");
        else if (this.around.catalogue().declared(step).map(one -> one.type().settings()).filter(CoreModule.Result.class::isAssignableFrom).isPresent() || this.around.catalogue().isInput(step))
            this.tell("inside." + changed, "can't be changed: it is an input or a result of " + this.step.type());
    }

    /** The values of the inputs that aren't linked, by key. */
    private Map<String, Object> given(CheckedFlow flow, Map<String, Link> links)
    {
        var config = this.step.config() == null ? Formats.JSON.createObjectNode() : this.step.config();
        config.propertyNames().stream().filter(key -> !flow.inputs().containsKey(key)).forEach(key -> this.tell(key, "isn't one of the settings"));
        Map<String, Object> given = new HashMap<>();
        flow.inputs().forEach((key, asked) -> {
            var input = asked.input();
            var written = input.writtenIn(config);
            var value = written.isPresent() ? written.flatMap(input::read) : input.byDefault();
            if (links.containsKey(key))
                written.ifPresent(_ -> this.tell(key, "is set twice: by the link from " + links.get(key).step() + ", and as a setting. Remove one of them"));
            else if (value.isPresent())
                given.put(key, value.get());
            else if (written.isPresent())
                this.tell(key, input.refusal(written.get()));
            else
                this.tell("its input " + key + " isn't linked, and has no value");
        });
        return given;
    }

    private void tell(String message)
    {
        this.problems.add(Problem.of(this.name, message));
    }

    private void tell(String setting, String message)
    {
        this.problems.add(new Problem(Optional.of(this.name), Optional.of(setting), message));
    }

    private static List<String> names(List<Port> ports)
    {
        return ports.stream().map(Port::name).toList();
    }

    /**
     * What a step can refer to.
     *
     * @param flows those that the steps are, by the names of the steps
     * @param within the types of the flows that this one is in, and its own
     */
    record Around(Catalogue catalogue, FlowDefinition flow, Map<String, CheckedFlow> flows, List<String> within)
    {
        private Optional<CheckedFlow> flowOf(String name)
        {
            return Optional.ofNullable(this.flows.get(name));
        }

        /** Empty if its type isn't there. */
        private Optional<Ports> portsOf(String name, FlowDefinition.Step step)
        {
            return this.catalogue.declared(step).map(one -> new Ports(one.type().inputs(), one.type().outputs())).or(() -> this.flowOf(name).map(CheckedFlow::ports));
        }
    }

    /**
     * @param ready empty if something of its own is wrong. It is there if only its links are
     * @param connection the one it uses, if it is there and of the right type
     * @param follows the steps that it takes something from, among those that are there
     */
    record Outcome(Optional<ReadyStep> ready, Optional<String> connection, Set<String> follows, List<Problem> problems) {}
}
