package com.noleme.flow.connect.module.internal.check;

import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.FlowDefinition.Change;
import com.noleme.flow.connect.module.definition.FlowDefinition.Step;
import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.item.Items;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Puts what a flow is given where its settings name it, as in {@code crawled/${day}.csv}. This is done to the text of the settings,
 * before any of them is read: it's the same for all of them, and no type of step knows of it.
 * <p>
 * A setting that is only {@code ${most}} is the value itself, such as a number or a list. {@code $${most}} is that text, without a
 * dollar.
 */
final class References
{
    private final Map<String, Argument> arguments;
    private final List<Problem> problems = new ArrayList<>();
    private final List<Problem> awaited = new ArrayList<>();
    private final Set<CheckedFlow.Taken> found = new LinkedHashSet<>();

    /* An escape, or a reference with its key */
    private static final Pattern REFERENCE = Pattern.compile("\\$\\$\\{|\\$\\{([^{}]*)}");
    private static final Pattern START = Pattern.compile("\\$\\{");
    private static final Pattern ESCAPED = Pattern.compile("\\$\\$\\{");

    /** What an input of the flow stands for in its settings. */
    sealed interface Argument
    {
        record Known(JsonNode value) implements Argument
        {
            /** A whole number stays one, however it was typed: a setting that counts doesn't take 12.0. */
            static Known of(Object value)
            {
                return new Known(value instanceof BigDecimal number && number.stripTrailingZeros().scale() <= 0
                    ? Formats.JSON.getNodeFactory().numberNode(number.toBigIntegerExact())
                    : Items.json(value));
            }
        }

        /** Its value comes with the run: nothing is wrong. */
        record Awaited() implements Argument {}

        /** @param why it can't have a value, even then */
        record Unknown(String why) implements Argument {}
    }

    /**
     * @param flow with the values in it. What looks like a reference in them is escaped: it can be filled again, which changes nothing
     * @param problems the references that can't be replaced. They are left as they are, with the text around them
     * @param awaited those that a run replaces, left in the same way
     * @param taken the settings of each step that name an input, by the step
     */
    record Filled(FlowDefinition flow, List<Problem> problems, List<Problem> awaited, Map<String, Set<CheckedFlow.Taken>> taken)
    {
        /** The settings of a step that are left as they are: there is nothing to tell of them yet. */
        Set<String> open(String step)
        {
            return Stream.concat(this.problems.stream(), this.awaited.stream())
                .filter(problem -> problem.step().filter(step::equals).isPresent())
                .flatMap(problem -> problem.setting().stream())
                .collect(Collectors.toSet())
            ;
        }
    }

    private References(Map<String, Argument> arguments)
    {
        this.arguments = arguments;
    }

    /** @param arguments what each input stands for, by key */
    static Filled fill(FlowDefinition flow, Catalogue catalogue, Map<String, Argument> arguments)
    {
        var references = new References(arguments);
        Map<String, Step> steps = new LinkedHashMap<>();
        Map<String, Set<CheckedFlow.Taken>> taken = new HashMap<>();
        flow.steps().forEach((name, step) -> {
            int before = references.problems.size(), awaited = references.awaited.size();
            steps.put(name, catalogue.isInput(step) ? references.refuse(step) : references.fill(step));
            references.problems.subList(before, references.problems.size()).replaceAll(problem -> problem.in(name));
            references.awaited.subList(awaited, references.awaited.size()).replaceAll(problem -> problem.in(name));
            taken.put(name, new LinkedHashSet<>(references.found));
            references.found.clear();
        });
        return new Filled(new FlowDefinition(flow.description(), flow.connections(), steps), references.problems.stream().distinct().toList(), references.awaited.stream().distinct().toList(), taken);
    }

    /** What the settings of a step that name an input are made of, by where they are. Those of the steps that it changes are left out. */
    static Map<String, List<Piece>> named(Step step)
    {
        Map<String, List<Piece>> named = new LinkedHashMap<>();
        BiFunction<String, String, JsonNode> reader = (text, path) -> {
            if (isOpen(text))
                named.put(path, pieces(text));
            return StringNode.valueOf(text);
        };
        each(step.config(), "", reader);
        step.with().forEach((name, config) -> each(config, "with." + name, reader));
        return named;
    }

    private static List<Piece> pieces(String text)
    {
        List<Piece> pieces = new ArrayList<>();
        var before = new StringBuilder();
        var found = REFERENCE.matcher(text);
        while (found.find())
        {
            found.appendReplacement(before, "");
            if (found.group(1) == null)
            {
                before.append("${");
                continue;
            }
            if (!before.isEmpty())
                pieces.add(new Piece.Text(before.toString()));
            before.setLength(0);
            pieces.add(new Piece.Key(found.group(1).strip()));
        }
        found.appendTail(before);
        if (!before.isEmpty())
            pieces.add(new Piece.Text(before.toString()));
        return pieces;
    }

    /** Whether a setting that is filled still has a reference. */
    static boolean isOpen(String text)
    {
        return REFERENCE.matcher(text).results().anyMatch(found -> found.group(1) != null);
    }

    /** The settings of a step as they are read, once they are filled. What it changes inside is for the flow that it is. */
    static Step plain(Step step)
    {
        return with(step, plain(step.config()), mapped(step.with(), (_, config) -> plain(config)), step.inside());
    }

    /** @param config may be null */
    static ObjectNode plain(ObjectNode config)
    {
        return each(config, "", (text, _) -> StringNode.valueOf(ESCAPED.matcher(text).replaceAll(Matcher.quoteReplacement("${"))));
    }

    private Step fill(Step step)
    {
        return with(step, this.fill(step.config(), ""), this.fillAll(step.with(), "with."), this.fillInside(step.inside(), "inside."));
    }

    /** The inputs are what the references are to. */
    private Step refuse(Step step)
    {
        each(step.config(), "", (text, path) -> {
            REFERENCE.matcher(text).results().filter(found -> found.group(1) != null).forEach(found -> this.tell(path, "has ${" + found.group(1) + "}, and an input can't take the value of another"));
            return StringNode.valueOf(text);
        });
        return step;
    }

    private Map<String, ObjectNode> fillAll(Map<String, ObjectNode> with, String path)
    {
        return mapped(with, (name, config) -> this.fill(config, path + name));
    }

    private Map<String, Change> fillInside(Map<String, Change> inside, String path)
    {
        return mapped(inside, (name, change) -> new Change(
            change.connection(),
            this.fill(change.config(), path + name),
            change.maxParallelism(),
            change.nonFatal(),
            change.with().map(with -> this.fillAll(with, path + name + ".with.")),
            this.fillInside(change.inside(), path + name + ".inside.")
        ));
    }

    private ObjectNode fill(ObjectNode config, String path)
    {
        return each(config, path, this::fill);
    }

    private JsonNode fill(String text, String path)
    {
        var whole = REFERENCE.matcher(text);
        if (whole.matches())
            return this.valueOf(whole.group(1), path) instanceof Argument.Known(var value) ? escaped(value) : StringNode.valueOf(text);

        var filled = new StringBuilder();
        var found = REFERENCE.matcher(text);
        boolean isFilled = false, isOpen = false;
        while (found.find())
        {
            var key = found.group(1);
            var value = key == null ? Optional.of("${") : this.textOf(key, path);
            isFilled |= key != null;
            isOpen |= value.isEmpty();
            found.appendReplacement(filled, Matcher.quoteReplacement(value.orElse("")));
        }
        /* As a whole, since a value and what follows it can make a reference together */
        return isFilled && !isOpen ? escaped(StringNode.valueOf(found.appendTail(filled).toString())) : StringNode.valueOf(text);
    }

    private Optional<String> textOf(String key, String path)
    {
        if (!(this.valueOf(key, path) instanceof Argument.Known(var value)))
            return Optional.empty();
        if (value.isValueNode())
            return Optional.of(value.asString());
        this.tell(path, "has ${" + key + "} in a text, and " + key.strip() + " is " + (value.isArray() ? "a list" : "an object") + ": it can only be the whole setting");
        return Optional.empty();
    }

    private Argument valueOf(String key, String path)
    {
        var argument = this.arguments.getOrDefault(key.strip(), new Argument.Unknown("no input has that key. Write $${" + key + "} for that text itself"));
        if (this.arguments.containsKey(key.strip()))
            this.found.add(new CheckedFlow.Taken(key.strip(), path));
        switch (argument) {
            case Argument.Known _ -> {}
            case Argument.Awaited _ -> this.awaited.add(Problem.ofFlow("has ${" + key + "}, and only a run gives " + key.strip()).under(path));
            case Argument.Unknown(var why) -> this.tell(path, "has ${" + key + "}, and " + why);
        }
        return argument;
    }

    private void tell(String path, String message)
    {
        this.problems.add(Problem.ofFlow(message).under(path));
    }

    /** As it is written in the settings of a step, for {@link #plain} to give it back. */
    static JsonNode escaped(JsonNode value)
    {
        return each(value, "", (text, _) -> StringNode.valueOf(START.matcher(text).replaceAll(Matcher.quoteReplacement("$${"))));
    }

    /**
     * A copy with other texts, at any depth. The names of the settings stay.
     *
     * @param node may be null
     * @param change is given a text, and where it is
     */
    @SuppressWarnings("unchecked")
    private static <N extends JsonNode> N each(N node, String path, BiFunction<String, String, JsonNode> change)
    {
        return (N) switch (node) {
            case null -> null;
            case ObjectNode object -> {
                var copy = Formats.JSON.createObjectNode();
                object.properties().forEach(one -> copy.set(one.getKey(), each(one.getValue(), path.isEmpty() ? one.getKey() : path + "." + one.getKey(), change)));
                yield copy;
            }
            case ArrayNode array -> {
                var copy = Formats.JSON.createArrayNode();
                for (int i = 0; i < array.size(); i++)
                    copy.add(each(array.get(i), path + "[" + i + "]", change));
                yield copy;
            }
            case StringNode text -> change.apply(text.asString(), path);
            default -> node;
        };
    }

    private static <T> Map<String, T> mapped(Map<String, T> all, BiFunction<String, T, T> change)
    {
        var copy = new LinkedHashMap<>(all);
        copy.replaceAll(change);
        return copy;
    }

    private static Step with(Step step, ObjectNode config, Map<String, ObjectNode> with, Map<String, Change> inside)
    {
        return new Step(step.type(), step.connection(), step.in(), config, step.maxParallelism(), step.nonFatal(), with, inside);
    }
}
