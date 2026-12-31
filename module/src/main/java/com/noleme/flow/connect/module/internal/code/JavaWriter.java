package com.noleme.flow.connect.module.internal.code;

import com.noleme.flow.Concurrency;
import com.noleme.flow.Flow;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.code.JavaCode;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.internal.check.Catalogue;
import com.noleme.flow.connect.module.internal.check.CheckedFlow;
import com.noleme.flow.connect.module.internal.check.CheckedFlow.Shared;
import com.noleme.flow.connect.module.internal.code.Method.Kept;
import com.noleme.flow.connect.module.internal.core.CoreVariable;
import com.noleme.flow.connect.module.internal.core.FlowInput;
import com.noleme.flow.connect.module.internal.settings.Settings;
import com.noleme.flow.connect.module.internal.step.StepClass;
import com.noleme.flow.connect.module.secret.EnvironmentSecretResolver;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.variable.RunContext;
import com.noleme.flow.connect.module.variable.VariableProvider;

import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Writes a flow as the Java class that a person would write for it: a method that makes its nodes, one for each flow that is a step, and a
 * {@code main} that opens its connections and runs it once. {@link MethodWriter} writes the methods.
 */
public final class JavaWriter
{
    private final Catalogue catalogue;
    private final Predicate<Class<?>> isOwn;
    private final RunContext known;
    private final JavaTypes types;
    /* For what isn't a setting of a step */
    private final JavaValues values;
    private final Names names = new Names(Stream.concat(Names.OF_OBJECTS.stream(), Stream.of(OF, "main")).toList());
    private final Map<Use, Method> methods = new LinkedHashMap<>();

    static final String NOW = "now";
    private static final String OF = "of";
    private static final String YET = ", which can't be written in Java yet";

    private JavaWriter(Catalogue catalogue, Predicate<Class<?>> isOwn, RunContext known, String className)
    {
        this.known = known;
        this.isOwn = isOwn;
        this.catalogue = catalogue;
        this.types = new JavaTypes(className);
        this.values = new JavaValues(this.types, new NamedInputs(Map.of(), Map.of(), new Conversions(this.types)));
    }

    /**
     * @param name that of the flow, which the class is named after
     * @param isOwn whether other code can't have a class. The steps that need one are comments
     * @param known what the variables that tell of the flow are made from
     */
    public static JavaCode write(CheckedFlow flow, Catalogue catalogue, String name, Predicate<Class<?>> isOwn, RunContext known)
    {
        if (!flow.problems().isEmpty())
            return new JavaCode.Refused(flow.problems());
        if (flow.steps().isEmpty() && flow.awaited().isEmpty())
            return new JavaCode.Refused(List.of(Problem.ofFlow("has no step")));
        /* Its type isn't known without one */
        if (!flow.awaited().isEmpty())
            return new JavaCode.Refused(flow.awaited().stream().map(problem -> new Problem(problem.step(), problem.setting(), problem.message() + ". To write it in Java, give that input a default or an example")).toList());
        var className = Names.ofClass(name);
        return new JavaWriter(catalogue, isOwn, known, className).write(flow, className);
    }

    private JavaCode write(CheckedFlow flow, String className)
    {
        var usable = this.usable(flow);
        if (!usable.equals(flow) && usable.steps().values().stream().allMatch(LeftOut::isInput))
            return new JavaCode.Refused(List.of(Problem.ofFlow("only has steps that work in this application, so there is no Java to export")));
        var of = new MethodWriter(this, flow, Set.of(), false).write(OF, JavaTypes.RESULTS);
        if (!of.problems().isEmpty())
            return new JavaCode.Refused(of.problems());
        if (of.kept().isEmpty())
            return new JavaCode.Refused(List.of(Problem.ofFlow("only asks for its inputs: there is nothing to run")));
        try {
            var parts = Stream.of(
                Stream.of(of.text(), this.main(flow, of)),
                this.methods.values().stream().map(Method::text),
                Stream.of(this.record("public", of)),
                this.methods.values().stream().filter(method -> method.record().isPresent()).map(method -> this.record("private", method))
            ).flatMap(some -> some).collect(Collectors.joining("\n"));
            var body = comment(flow.definition().description()) + "public final class " + className + "\n{\n" + JavaValues.indented(parts.stripTrailing()) + "\n}\n";
            /* Blank lines have no spaces */
            var text = body.replaceAll("(?m)^ +$", "");
            return new JavaCode.Written(className, this.types.importsOf(text) + "\n" + text);
        }
        catch (IllegalArgumentException e) {
            return new JavaCode.Refused(List.of(Problem.ofFlow(InvalidFlow.firstLine(e))));
        }
    }

    CheckedFlow usable(CheckedFlow flow)
    {
        return LeftOut.of(flow, this.isOwn);
    }

    VariableProvider variable(String name)
    {
        return this.catalogue.variables().all().get(name);
    }

    /** Whether it is made from the time of the run. */
    boolean isOfNow(String variable)
    {
        return this.variable(variable) instanceof CoreVariable core && core.inJava().filter(java -> java.startsWith(NOW + ".")).isPresent();
    }

    JavaTypes types()
    {
        return this.types;
    }

    /**
     * The method that makes the nodes of a flow that is a step.
     *
     * @param type such as {@code flows.orders-of-the-day}
     * @param linked the inputs that are nodes, by key
     */
    Method methodOf(String type, CheckedFlow flow, Set<String> linked)
    {
        var use = new Use(flow.definition(), linked);
        if (!this.methods.containsKey(use))
        {
            var name = type.substring(FlowDefinition.FLOWS.length() + 1);
            this.methods.put(use, new MethodWriter(this, flow, linked, true).write(this.names.of(name, "Flow"), Names.ofClass(name)));
        }
        return this.methods.get(use);
    }

    /** @param description that of a flow */
    static String comment(Optional<String> description)
    {
        if (description.isEmpty())
            return "";
        /* Java reads an escape in a comment too */
        var words = description.get().replace("*/", "*&#47;").replace("\\u", "&#92;u").strip().split("\\s+");
        var lines = new ArrayList<>(List.of(new StringBuilder(" *")));
        for (var word : words)
        {
            if (lines.getLast().length() + word.length() > JavaStyle.DEFAULT.width())
                lines.add(new StringBuilder(" *"));
            lines.getLast().append(' ').append(word);
        }
        return "/**\n" + String.join("\n", lines) + "\n */\n";
    }

    private String record(String access, Method method)
    {
        return access + " record " + method.record().orElseThrow() + "(" + method.kept().stream().map(one -> one.type() + " " + one.component()).collect(Collectors.joining(", ")) + ") {}\n";
    }

    /** Runs it once, with its connections and the defaults of its inputs. */
    private String main(CheckedFlow flow, Method of)
    {
        var given = new ArrayList<>(of.connections().values());
        flow.inputs().values().forEach(asked -> given.add(this.valueOf(asked.input())));
        of.variables().keySet().forEach(name -> given.add(this.valueOf(this.variable(name))));
        var run = new StringBuilder(of.variables().keySet().stream().anyMatch(this::isOfNow) ? "var " + NOW + " = " + this.types.name(ZonedDateTime.class) + ".now();\n" : "");
        run.append("var results = of(" + String.join(", ", given) + ");\n");
        run.append("var output = ").append(this.types.name(Flow.class)).append(".createParallel(").append(this.types.name(Concurrency.class)).append(".of(4), ")
            .append(of.kept().stream().map(one -> "results." + one.component() + "()").collect(Collectors.joining(", "))).append(").run();");
        of.kept().stream().filter(one -> one.end().isEmpty()).map(Kept::component)
            .forEach(result -> run.append("\nSystem.out.println(\"").append(result).append(": \" + output.get(results.").append(result).append("()));"));

        var body = of.connections().isEmpty() ? run.toString() : this.opened(of.connections(), run.toString());
        return "public static void main(String[] args) throws Exception\n{\n" + JavaValues.indented(body) + "\n}\n";
    }

    /** With its connections, some of which have to be closed. */
    private String opened(Map<Shared, String> connections, String run)
    {
        var kept = new StringBuilder();
        var closed = new ArrayList<String>();
        connections.forEach((shared, variable) -> {
            var opened = "var " + variable + " = " + this.open(shared);
            if (this.isA(AutoCloseable.class, shared))
                closed.add(opened);
            else
                kept.append(opened).append(";\n");
        });
        if (connections.keySet().stream().anyMatch(shared -> !this.isItsSettings(shared)))
            kept.insert(0, "var secrets = new " + this.types.name(EnvironmentSecretResolver.class) + "(\"FLOW_SECRET_\");\n");
        if (closed.isEmpty())
            return kept.append(run).toString();
        var all = closed.size() == 1 ? closed.getFirst() : "\n" + JavaValues.indented(String.join(";\n", closed)) + "\n";
        return kept.append("try (").append(all).append(") {\n").append(JavaValues.indented(run)).append("\n}").toString();
    }

    /** Whether what the steps need is only what the file tells, such as a folder. */
    private boolean isItsSettings(Shared connection)
    {
        var module = this.moduleOf(connection);
        return module.connection().orElseThrow().settings() == module.needs();
    }

    /** Whether what its settings open is one. It may be several things, as in {@code <P extends DataSource & AutoCloseable> P open(…)}. */
    private boolean isA(Class<?> type, Shared connection)
    {
        var settings = this.moduleOf(connection).connection().orElseThrow().settings();
        if (this.isItsSettings(connection))
            return type.isAssignableFrom(settings);
        try {
            var opened = settings.getMethod("open", SecretResolver.class).getGenericReturnType();
            var all = opened instanceof TypeVariable<?> several ? several.getBounds() : new Type[] {opened};
            return Arrays.stream(all).map(StepClass::raw).anyMatch(type::isAssignableFrom);
        }
        catch (NoSuchMethodException _) {
            return false;
        }
    }

    /** The settings of a connection are a record, which opens it, or is it. */
    private String open(Shared connection)
    {
        var module = this.moduleOf(connection);
        if (!this.isA(module.needs(), connection))
            throw new IllegalArgumentException("the connection " + connection.name() + " is of the type " + connection.connection().type() + YET);
        if (!(Settings.read(module.connection().orElseThrow().settings(), connection.connection().config()) instanceof Settings.Read<?>(var settings)))
            throw new IllegalStateException(connection.name() + " was checked, and its settings can't be read");
        return this.values.of(settings) + (this.isItsSettings(connection) ? "" : ".open(secrets)");
    }

    FlowModule<?> moduleOf(Shared connection)
    {
        return this.catalogue.modules().get(connection.connection().type());
    }

    /** One that is neither of the time nor of the flow has its example, to replace. */
    private String valueOf(VariableProvider variable)
    {
        /* For their imports, if they are in the text */
        List.of(DateTimeFormatter.class, ChronoUnit.class, UUID.class).forEach(this.types::name);
        if (variable instanceof CoreVariable core)
            return core.inJava().orElseGet(() -> this.values.of(core.valueFor(this.known).<Object>map(value -> value).orElse(core.example())));
        return this.values.ofAny(variable.example(), variable.example().getClass(), "");
    }

    /** By default, or else its example. Without any, it's an empty value to fill in. */
    private String valueOf(FlowInput input)
    {
        var value = input.byDefault().isPresent() ? input.byDefault() : input.example();
        return value.isPresent() ? this.values.ofAny(value.get(), Conversions.settingOf(input), "") : switch (input) {
            case FlowInput.Line _, FlowInput.Text _ -> "\"\"";
            case FlowInput.Choice(_, var choices, _, _) -> this.values.of(choices.getFirst());
            case FlowInput.Number _ -> this.types.name(BigDecimal.class) + ".ZERO";
            case FlowInput.Date _ -> this.types.name(LocalDate.class) + ".now()";
            case FlowInput.Flag _ -> "false";
            case FlowInput.Many _ -> this.types.name(List.class) + ".of()";
            case FlowInput.Json _ -> this.types.name(Map.class) + ".of()";
        };
    }

    /**
     * Steps that use a flow in the same way call the same method.
     *
     * @param linked the inputs that are nodes, by key
     */
    private record Use(FlowDefinition flow, Set<String> linked) {}
}
