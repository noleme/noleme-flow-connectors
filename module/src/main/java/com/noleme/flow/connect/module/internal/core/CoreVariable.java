package com.noleme.flow.connect.module.internal.core;

import com.noleme.flow.connect.module.variable.RunContext;
import com.noleme.flow.connect.module.variable.VariableProvider;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * The variables that every file has.
 *
 * @param inJava what gives it from {@code now}, a {@code ZonedDateTime}. Empty for what is known of the flow as it is written in Java
 */
public record CoreVariable(String name, String description, Object example, Optional<String> inJava, Function<RunContext, Optional<?>> value) implements VariableProvider
{
    /* Without colons: the name of a file can't have any on Windows */
    private static final String TIME = "HH-mm-ss";

    static final List<VariableProvider> ALL = List.of(
        new CoreVariable("now.date", "The day of the run. A run that starts late, or that lasts, keeps the day that it was for", LocalDate.of(2026, 12, 25),
            Optional.of("now.toLocalDate()"), run -> Optional.of(run.at().toLocalDate())),
        new CoreVariable("now.time", "The time of the run, such as 08-30-00, which the name of a file can have. It is the same for all its steps", "08-30-00",
            Optional.of("now.format(DateTimeFormatter.ofPattern(\"" + TIME + "\"))"), run -> Optional.of(run.at().format(DateTimeFormatter.ofPattern(TIME)))),
        new CoreVariable("flow.uid", "What identifies the flow. It never changes", "54069f99-40d3-471a-975b-64a7a462163a", Optional.empty(), RunContext::uid),
        new CoreVariable("flow.name", "The name that other flows use the flow by. It has none until it is saved", "orders-of-the-day", Optional.empty(), RunContext::name),
        new CoreVariable("flow.title", "The title that the flow is shown with", "Orders of the day", Optional.empty(), RunContext::title)
    );

    @Override
    public Optional<?> valueFor(RunContext run)
    {
        return this.value.apply(run);
    }
}
