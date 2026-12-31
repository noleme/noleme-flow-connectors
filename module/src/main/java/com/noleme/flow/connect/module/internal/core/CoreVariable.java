package com.noleme.flow.connect.module.internal.core;

import com.noleme.flow.connect.module.variable.RunContext;
import com.noleme.flow.connect.module.variable.VariableProvider;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * The variables that every file has.
 *
 * @param inJava what gives it when the class runs, which can be from {@code now}, a {@code ZonedDateTime}. Empty for what is known of the flow as it is written in Java
 */
public record CoreVariable(String name, String description, Object example, Optional<String> inJava, Function<RunContext, Optional<?>> value) implements VariableProvider
{
    /* Without colons: the name of a file can't have any on Windows */
    private static final String TIME = "HH-mm-ss";
    private static final String INSTANT = "now.toInstant().truncatedTo(ChronoUnit.SECONDS).toString()";

    static final List<VariableProvider> ALL = List.of(
        new CoreVariable("now.date", "The day of the run. A run that starts late, or that lasts, keeps the day that it was for", LocalDate.of(2026, 12, 25),
            Optional.of("now.toLocalDate()"), run -> Optional.of(run.at().toLocalDate())),
        new CoreVariable("now.time", "The time of the run, such as 08-30-00, which the name of a file can have. It is the same for all its steps", "08-30-00",
            Optional.of("now.format(DateTimeFormatter.ofPattern(\"" + TIME + "\"))"), run -> Optional.of(run.at().format(DateTimeFormatter.ofPattern(TIME)))),
        new CoreVariable("now.instant", "The date and the time of the run in UTC, as an API takes them. As the day, they are those that it was for", "2026-12-25T07:30:00Z",
            Optional.of(INSTANT), run -> Optional.of(instant(run.at().toInstant()))),
        new CoreVariable("flow.uid", "What identifies the flow. It never changes", "54069f99-40d3-471a-975b-64a7a462163a", Optional.empty(), RunContext::uid),
        new CoreVariable("flow.name", "The name that other flows use the flow by. It has none until it is saved", "orders-of-the-day", Optional.empty(), RunContext::name),
        new CoreVariable("flow.title", "The title that the flow is shown with", "Orders of the day", Optional.empty(), RunContext::title),
        new CoreVariable("run.uid", "What identifies the run, from its start. No other run has it, so the name of a file can have it to be the only one", "0b9f6c1e-7a52-4c1b-9d0e-2f4a8c35d617",
            Optional.of("UUID.randomUUID().toString()"), run -> run.run().map(RunContext.Run::uid)),
        new CoreVariable("run.started-at", "When the run really started, in UTC. It is after now.instant for a run that had to wait", "2026-12-25T07:30:04Z",
            Optional.of(INSTANT), run -> run.run().map(started -> instant(started.startedAt())))
    );

    @Override
    public Optional<?> valueFor(RunContext run)
    {
        return this.value.apply(run);
    }

    private static String instant(Instant time)
    {
        return time.truncatedTo(ChronoUnit.SECONDS).toString();
    }
}
