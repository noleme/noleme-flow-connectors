package com.noleme.flow.connect.module.definition;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * A flow as data: what a file, an API or a UI holds.
 *
 * @param description what it is for, in words
 * @param connections by name, those that only this flow uses
 * @param steps by name, in the order they are written
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FlowDefinition(Optional<String> description, Map<String, Connection> connections, Map<String, Step> steps)
{
    /** Comes before the name of a flow that is a step of another, in the type of that step: {@code flows.orders}. */
    public static final String FLOWS = "flows";
    public FlowDefinition
    {
        description = description == null ? Optional.empty() : description;
        connections = filled(connections, new Connection(null, null));
        steps = filled(steps, new Step(null, Optional.empty(), List.of(), null, Optional.empty(), Optional.empty(), null, null, null));
    }

    /**
     * Reads YAML, or JSON. A text with nothing, or only comments, is a flow without steps.
     *
     * @throws InvalidFlow if it can't be read, which tells where
     */
    public static FlowDefinition ofYaml(String text)
    {
        try {
            var isEmpty = text.lines().allMatch(line -> line.isBlank() || line.stripLeading().startsWith("#"));
            var flow = isEmpty ? null : Formats.YAML.readValue(text, FlowDefinition.class);
            return flow == null ? new FlowDefinition(Optional.empty(), null, null) : flow;
        }
        catch (JacksonException e) {
            throw new InvalidFlow(List.of(Problem.ofFlow(unreadable(e))));
        }
    }

    /** {@link #ofYaml} reads it back. */
    public String toYaml()
    {
        return Formats.YAML.writeValueAsString(this);
    }

    /** As {@link #ofYaml}, from a file. */
    public static FlowDefinition read(Path file)
    {
        try {
            return ofYaml(Files.readString(file));
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The parser's own words, without the copy of the text that it puts among them, in lines that start with a space. */
    private static String unreadable(JacksonException e)
    {
        var message = e.getOriginalMessage().lines().filter(line -> !line.isBlank() && !line.startsWith(" ")).collect(Collectors.joining(", "));
        return e.getLocation() != null && e.getLocation().getLineNr() > 0 ? "Line " + e.getLocation().getLineNr() + ": " + message : message;
    }

    /** With the connections that several flows share. Its own hide those of the same name. */
    public FlowDefinition within(Map<String, Connection> shared)
    {
        var all = new LinkedHashMap<>(shared);
        all.putAll(this.connections);
        return new FlowDefinition(this.description, all, this.steps);
    }

    /** Only that step, linked to nothing, with the connections. It has no step if there is none of that name. */
    public FlowDefinition alone(String step)
    {
        return new FlowDefinition(Optional.empty(), this.connections, Optional.ofNullable(this.steps.get(step))
            .map(one -> Map.of(step, new Step(one.type(), one.connection(), List.of(), one.config(), one.maxParallelism(), one.nonFatal(), one.with(), one.inside(), Map.of())))
            .orElse(Map.of()));
    }

    /** A name with nothing after it, as when someone is still writing the file, has no type. */
    private static <T> Map<String, T> filled(Map<String, T> written, T empty)
    {
        var all = new LinkedHashMap<String, T>();
        if (written != null)
            written.forEach((name, one) -> all.put(name, one == null ? empty : one));
        return Collections.unmodifiableMap(all);
    }

    /**
     * Where the steps of a module find what they need. Two flows can use it, or two runtimes: each opens its own.
     *
     * @param type the name of the module, such as {@code s3}
     * @param config its settings, which its module declares
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record Connection(String type, ObjectNode config) {}

    /**
     * @param type such as {@code s3.list}
     * @param connection the one it uses. It can be left out if there is only one of its type
     * @param in what it is given, in the order of its type's inputs: a step, such as {@code files}, or one of its outputs, such as
     *           {@code opened.content}
     * @param config the settings of its type
     * @param maxParallelism how many items at once, for a type that starts a stream
     * @param nonFatal whether the run goes on without the values it fails for, for a type that makes one node
     * @param with the settings of each wrapper it is called through, by names such as {@code resilience.retry}, for a
     *             type that makes one node. Their order doesn't matter
     * @param inside changes to the steps of the flow that it is, by their names. The flow itself, and its other uses, stay as they are
     * @param onError the outputs that its failures go to, by their names, for a type that makes one node. The first that takes a failure has it:
     *                {@code nonFatal} is for the others
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record Step(
        String type,
        Optional<String> connection,
        @JsonFormat(with = {JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY, JsonFormat.Feature.WRITE_SINGLE_ELEM_ARRAYS_UNWRAPPED}) List<String> in,
        ObjectNode config,
        Optional<Integer> maxParallelism,
        Optional<Boolean> nonFatal,
        Map<String, ObjectNode> with,
        Map<String, Change> inside,
        Map<String, Branch> onError
    ) {
        public Step
        {
            connection = connection == null ? Optional.empty() : connection;
            in = in == null ? List.of() : in.stream().map(from -> from == null ? "" : from).toList();
            maxParallelism = maxParallelism == null ? Optional.empty() : maxParallelism;
            nonFatal = nonFatal == null ? Optional.empty() : nonFatal;
            with = filled(with, Formats.JSON.createObjectNode());
            inside = filled(inside, Change.NONE);
            onError = filled(onError, Branch.ALL);
        }
    }

    /**
     * What takes some of the failures of a step, and gives them to those that follow it as an output of that step. Without anything, it takes
     * them all. It has one of these at most.
     *
     * @param type the class of the exception, or of one that it comes from, such as {@code ConnectException}. It can be a parent of it
     * @param matching a regular expression, to find in the text of the failure
     * @param condition what gives true if it takes the failure: a step, or one of its outputs. It is {@code if} in a file
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record Branch(Optional<String> type, Optional<String> matching, @JsonProperty("if") Optional<String> condition)
    {
        private static final Branch ALL = new Branch(null, null, null);

        public Branch
        {
            type = type == null ? Optional.empty() : type;
            matching = matching == null ? Optional.empty() : matching;
            condition = condition == null ? Optional.empty() : condition;
        }
    }

    /**
     * What a flow says of a step of another that it uses. What it leaves out stays as it is there.
     *
     * @param connection one of the flow that says it
     * @param config the settings that differ. One that is null is as if it wasn't set
     * @param with all that it is called through, instead of what it was
     * @param inside if the step is a flow in turn
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record Change(
        Optional<String> connection,
        ObjectNode config,
        Optional<Integer> maxParallelism,
        Optional<Boolean> nonFatal,
        Optional<Map<String, ObjectNode>> with,
        Map<String, Change> inside
    ) {
        private static final Change NONE = new Change(null, null, null, null, null, null);

        public Change
        {
            connection = connection == null ? Optional.empty() : connection;
            maxParallelism = maxParallelism == null ? Optional.empty() : maxParallelism;
            nonFatal = nonFatal == null ? Optional.empty() : nonFatal;
            with = with == null ? Optional.empty() : with.map(all -> filled(all, Formats.JSON.createObjectNode()));
            inside = filled(inside, NONE);
        }
    }
}
