package com.noleme.flow.playground.engine.schedule;

import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.module.variable.RunContext;
import com.noleme.flow.playground.engine.activation.Activation;
import com.noleme.flow.playground.engine.activation.Activation.Origin;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.schedule.When.Always;
import com.noleme.flow.playground.engine.schedule.When.Cron;
import com.noleme.flow.playground.engine.schedule.When.Every;
import com.noleme.flow.playground.engine.schedule.When.Every.Unit;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SchedulesTest
{
    private static final Duration PAUSE = Duration.ofSeconds(5);
    private static final Instant SINCE = Instant.parse("2027-01-05T10:00:00Z");

    @Test
    void aNightIsNotLostWhenTheClockGoesForward()
    {
        assertEquals(List.of("2027-03-27T02:30+01:00", "2027-03-28T03:30+02:00", "2027-03-29T02:30+02:00"), turns("30 2 * * *", "2027-03-26T12:00+01:00", 3));
        assertEquals(List.of("2027-03-28T01:30+01:00", "2027-03-28T03:00+02:00", "2027-03-28T03:30+02:00"), turns("*/30 * * * *", "2027-03-28T01:00+01:00", 3));
    }

    @Test
    void aNightRunsOnceWhenTheClockGoesBack()
    {
        assertEquals(List.of("2026-10-25T02:30+02:00", "2026-10-26T02:30+01:00"), turns("30 2 * * *", "2026-10-24T12:00+02:00", 2));
        assertEquals(List.of("2026-10-25T02:30+02:00", "2026-10-25T02:00+01:00", "2026-10-25T02:30+01:00", "2026-10-25T03:00+01:00"), turns("*/30 * * * *", "2026-10-25T02:00+02:00", 4));
    }

    @Test
    void afterAStopOnlyTheLastTurnCounts()
    {
        var nightly = new Cron("0 2 * * *", "Europe/Paris");
        assertEquals(at("2027-01-08T02:00+01:00"), nightly.last(at("2027-01-05T02:00+01:00"), at("2027-01-08T10:00+01:00")));
        assertEquals(at("2027-01-08T02:00+01:00"), nightly.last(at("2027-01-08T02:00+01:00"), at("2027-01-08T02:00+01:00")));
        assertEquals(at("2027-03-28T03:00+02:00"), nightly.last(at("2027-03-27T02:00+01:00"), at("2027-03-28T10:00+02:00")));

        /* Still counted from 10:00, and not from the time that it was looked at */
        var often = new Every(20, Unit.MINUTES);
        assertEquals(SINCE.plusSeconds(40 * 60), often.last(SINCE, SINCE.plusSeconds(59 * 60)));
        assertEquals(Optional.of(SINCE.plusSeconds(60 * 60)), often.after(SINCE.plusSeconds(40 * 60)));
    }

    @Test
    void whatIsNotATimeIsRefused()
    {
        assertEquals("\"nightly\" isn't a cron expression, such as 0 2 * * *: Cron expression contains 1 parts but we expect one of [5]", refused("nightly", "UTC"));
        assertEquals("The cron expression 0 0 30 2 * never matches any time", refused("0 0 30 2 *", "UTC"));
        assertEquals("There is no time zone Mars", refused("0 2 * * *", "Mars"));
        assertThrows(IllegalArgumentException.class, () -> new Every(0, Unit.MINUTES));
    }

    @Test
    void theTurnTellsTheDay()
    {
        var schedule = new Schedule("night", new Cron("30 0 * * *", "Europe/Paris"), Map.of("day", "${yesterday}", "name", "${flow.name} from ${yesterday} to ${now.date} ${now.time}, ${else}"), true, SINCE, Optional.empty(), 0);
        /* Which is still the 5th in UTC */
        assertEquals(Map.of("day", "2027-01-05", "name", "night from 2027-01-05 to 2027-01-06 00-30-00, ${else}"),
            schedule.inputsAt(new RunContext(Optional.empty(), Optional.of("night"), Optional.empty(), at("2027-01-06T00:30+01:00").atZone(schedule.when().dayIn())), new FlowTypes(List.of()).variables()));
    }

    @Test
    void whatIsAlwaysActiveWaitsLongerWhenItKeepsFailing()
    {
        assertEquals(Optional.of(SINCE), startsAgain());
        assertEquals(Optional.empty(), startsAgain(run(State.RUNNING, 10, 0)));
        assertEquals(Optional.of(SINCE.plusSeconds(20 + 5)), startsAgain(run(State.SUCCEEDED, 10, 10), run(State.FAILED, 0, 1)));
        assertEquals(Optional.of(SINCE.plusSeconds(31 + 20)), startsAgain(run(State.FAILED, 30, 1), run(State.FAILED, 20, 1), run(State.LOST, 10, 1), run(State.FAILED, 5, 1)));
        /* It worked for an hour, then failed */
        assertEquals(Optional.of(SINCE.plusSeconds(3_600 + 5)), startsAgain(run(State.FAILED, 0, 3_600)));
        /* Those of before it was set don't count */
        assertEquals(Optional.of(SINCE), startsAgain(run(State.FAILED, -10, 1), run(State.FAILED, -20, 1)));
        var many = new Activation[20];
        Arrays.setAll(many, i -> run(State.FAILED, 1_000 - i, 0));
        assertEquals(Optional.of(SINCE.plusSeconds(1_000 + 5 * 60)), startsAgain(many));
        assertEquals(Optional.empty(), new Always().after(SINCE));
    }

    private static Optional<Instant> startsAgain(Activation... latest)
    {
        return Schedules.startsAgain(SINCE, List.of(latest), PAUSE, Duration.ofMinutes(5));
    }

    /** @param asked in seconds after the schedule was set */
    private static Activation run(State state, long asked, long lasted)
    {
        var start = SINCE.plusSeconds(asked);
        return new Activation("run", "flow", "flow", Map.of(), Origin.ALWAYS, state, start, Optional.of(start), Optional.empty(), state.isOver() ? Optional.of(start.plusSeconds(lasted)) : Optional.empty());
    }

    private static List<String> turns(String expression, String from, int howMany)
    {
        var cron = new Cron(expression, "Europe/Paris");
        List<String> all = new ArrayList<>();
        for (var turn = at(from); all.size() < howMany; )
        {
            turn = cron.after(turn).orElseThrow();
            all.add(turn.atZone(ZoneId.of("Europe/Paris")).toOffsetDateTime().toString());
        }
        return all;
    }

    private static String refused(String expression, String zone)
    {
        return assertThrows(IllegalArgumentException.class, () -> new Cron(expression, zone)).getMessage();
    }

    private static Instant at(String time)
    {
        return OffsetDateTime.parse(time).toInstant();
    }
}
