package com.noleme.flow.connect.module.definition;

import com.noleme.flow.compiler.CompilationException;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Everything that is wrong with a flow, by step.
 */
public final class InvalidFlow extends CompilationException
{
    private final List<Problem> problems;

    /**
     * @param step empty when it is about the whole flow
     * @param setting where in the settings of the step, such as {@code limits.max} or {@code currencies[0]}
     */
    public record Problem(Optional<String> step, Optional<String> setting, String message)
    {
        public static Problem of(String step, String message)
        {
            return new Problem(Optional.of(step), Optional.empty(), message);
        }

        public static Problem ofFlow(String message)
        {
            return new Problem(Optional.empty(), Optional.empty(), message);
        }

        /** The same, about a step. */
        public Problem in(String step)
        {
            return new Problem(Optional.of(step), this.setting, this.message);
        }

        /** The same, whose setting is inside another. */
        public Problem under(String path)
        {
            return new Problem(this.step, Optional.of(path + this.setting.map("."::concat).orElse("")), this.message);
        }

        /** The same, told by a step that is the flow that has it. */
        public Problem inFlowOf(String step)
        {
            return of(step, "its flow has a problem: " + this);
        }

        /** The same, when it is about the settings of a connection. */
        public Problem ofConnection(String name)
        {
            return ofFlow("the connection " + name + ": " + this.setting.map(setting -> setting + " ").orElse("") + this.message);
        }

        @Override
        public String toString()
        {
            var place = Stream.of(this.step, this.setting).flatMap(Optional::stream).collect(Collectors.joining(" "));
            return place.isEmpty() ? this.message : place + ": " + this.message;
        }
    }

    public InvalidFlow(List<Problem> problems)
    {
        super(problems.stream().map(Problem::toString).collect(Collectors.joining(", ")));
        this.problems = List.copyOf(problems);
    }

    public List<Problem> problems()
    {
        return this.problems;
    }

    /** What an exception says, without the details that some libraries add below. */
    public static String firstLine(Throwable e)
    {
        return String.valueOf(e.getMessage()).lines().findFirst().orElse("");
    }
}
