package com.noleme.flow.connect.module.run;

import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.slice.SliceApplication;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Which step of a file something is about: noleme-flow only knows nodes, and the slices that they are in. Each step is a slice
 * with its name. One that is a flow has another in it, with its type, and then those of its own steps.
 */
public final class StepPath
{
    private static final Pattern IN_STEP = Pattern.compile("\\(in ([\\w-]+)#\\d+[/,]");

    private StepPath() {}

    /**
     * Which step an error or an event is about.
     *
     * @param told a message, or the label of a {@code FlowStep}
     */
    public static Optional<String> stepOf(String told)
    {
        var step = IN_STEP.matcher(told);
        return step.find() ? Optional.of(step.group(1)) : Optional.empty();
    }

    /**
     * Which output of its step an event is about.
     *
     * @param node the name of a {@code FlowStep}
     * @return empty for a node inside a flow that is used as a step
     */
    public static Optional<String> outputOf(String node)
    {
        return node.contains("/" + FlowDefinition.FLOWS + ".") ? Optional.empty() : Optional.of(node.substring(node.lastIndexOf('/') + 1));
    }

    /**
     * What to call something of the step whose nodes are being made: the steps that its flow is used by come first, as in
     * {@code orders/split}. A type whose steps tell something by a name needs it, as several steps can use the same flow.
     */
    public static String of(String name)
    {
        List<String> steps = new ArrayList<>();
        for (var slice = SliceApplication.current(); slice.isPresent(); slice = slice.get().enclosing())
        {
            if (slice.get().slice().orElse("").startsWith(FlowDefinition.FLOWS + "."))
                steps.addFirst(slice.get().enclosing().flatMap(SliceApplication::slice).orElseThrow());
        }
        return Stream.concat(steps.stream(), Stream.of(name)).collect(Collectors.joining("/"));
    }
}
