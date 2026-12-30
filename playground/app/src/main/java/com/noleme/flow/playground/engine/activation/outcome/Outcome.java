package com.noleme.flow.playground.engine.activation.outcome;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * What came out of an activation.
 *
 * @param results what {@code flow.collect} kept, by name
 * @param samples the latest values that {@code flow.sample} saw, by name
 * @param failures the latest values that a step failed for without stopping the run, by step, each with its error
 */
public record Outcome(List<Problem> problems, Map<String, Kept> results, Map<String, Kept> samples, Map<String, Kept> failures)
{
    public static final Outcome NONE = new Outcome(List.of(), Map.of(), Map.of(), Map.of());

    /* A cause can lead back to itself */
    private static final int DEEPEST = 20;

    /** With as much of each value as fits in that many bytes. */
    public Outcome within(int bytes)
    {
        return new Outcome(this.problems, each(this.results, one -> one.within(bytes)), each(this.samples, one -> one.latestWithin(bytes)), each(this.failures, one -> one.latestWithin(bytes)));
    }

    private static Map<String, Kept> each(Map<String, Kept> all, UnaryOperator<Kept> change)
    {
        var part = new LinkedHashMap<>(all);
        part.replaceAll((_, one) -> change.apply(one));
        return part;
    }

    /** Tells a failure with what is behind it, which can be the only part to say why: a pool can't connect, because the server isn't there. */
    public static String told(Throwable failure)
    {
        var told = new StringBuilder(failure.toString());
        Stream.iterate(failure, Objects::nonNull, Throwable::getCause)
            .limit(DEEPEST)
            /* Many repeat the message of their cause */
            .filter(cause -> told.indexOf(cause.getMessage() == null ? cause.toString() : cause.getMessage()) < 0)
            .forEach(cause -> told.append(", because of ").append(cause))
        ;
        return told.toString();
    }

    /** With another reason for its end. */
    public Outcome because(String message)
    {
        return new Outcome(List.of(Problem.ofFlow(message)), this.results, this.samples, this.failures);
    }

    /**
     * @param step the one that kept it. One of a flow that is a step comes after that: {@code orders/seen}
     * @param seen how many values there were, of which {@code value} may only have some
     * @param value a list if there were several
     * @param charts true if {@code value} is a chart, or a list of them. A value can look like one: this is what tells
     * @param cut true if {@code value} was too large, and lacks the end of its texts or of its lists
     */
    public record Kept(String step, int seen, JsonNode value, @JsonInclude(Include.NON_DEFAULT) boolean charts, @JsonInclude(Include.NON_DEFAULT) boolean cut)
    {
        private Kept within(int bytes)
        {
            var part = Values.cut(this.value, bytes);
            return part == this.value ? this : new Kept(this.step, this.seen, part, this.charts, true);
        }

        /** Its latest values are at the end. */
        private Kept latestWithin(int bytes)
        {
            var part = this.backwards().within(bytes);
            return part.cut() ? part.backwards() : this;
        }

        private Kept backwards()
        {
            var values = JsonNodeFactory.instance.arrayNode().addAll(new ArrayList<>(((ArrayNode) this.value).values()).reversed());
            return new Kept(this.step, this.seen, values, this.charts, this.cut);
        }
    }
}
