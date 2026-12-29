package com.noleme.flow.playground.engine.schedule;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.engine.activation.Activation.Origin;
import com.noleme.flow.playground.engine.activation.ActivationStore;
import com.noleme.flow.playground.storage.Database;
import jakarta.inject.Singleton;
import jakarta.transaction.Transactional;
import tools.jackson.core.type.TypeReference;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

/**
 * When the flows run by themselves: at most one schedule for each.
 */
@Singleton
public class ScheduleStore
{
    private final Database database;
    private final ActivationStore activations;

    private static final String ALWAYS = json(new When.Always());

    ScheduleStore(Database database, ActivationStore activations)
    {
        this.database = database;
        this.activations = activations;
    }

    public List<Schedule> all()
    {
        return this.database.query("select * from schedules", ScheduleStore::schedule);
    }

    public List<Schedule> on()
    {
        return this.database.query("select * from schedules where is_on = 1", ScheduleStore::schedule);
    }

    public Optional<Schedule> find(String flow)
    {
        return this.database.query("select * from schedules where flow = ?", ScheduleStore::schedule, flow).stream().findFirst();
    }

    /** One that is enabled, and that has no turns: it runs all the time. */
    public boolean isAlwaysActive(String flow)
    {
        return this.find(flow).filter(Schedule::isAlwaysActive).isPresent();
    }

    /** In place of the one that the flow has. */
    public void set(Schedule schedule)
    {
        this.database.update("""
            insert into schedules (flow, timing, inputs, is_on, since, next_at, skipped) values (?, ?, ?, ?, ?, ?, ?)
            on conflict (flow) do update set timing = excluded.timing, inputs = excluded.inputs, is_on = excluded.is_on, since = excluded.since, next_at = excluded.next_at, skipped = excluded.skipped
            """, schedule.flow(), json(schedule.when()), json(schedule.inputs()), schedule.isOn() ? 1L : 0L, schedule.since().toEpochMilli(), millis(schedule.next()), schedule.skipped());
    }

    public void remove(String flow)
    {
        this.database.update("delete from schedules where flow = ?", flow);
    }

    /** Someone stopped that run: if its flow is always active, it doesn't start again. A schedule that was set since then stays. */
    public void holdAfter(String activation)
    {
        this.database.update("""
            update schedules set is_on = 0
            where timing = ? and exists (select 1 from activations a where a.id = ? and a.flow = schedules.flow and a.origin = ? and a.asked_at >= schedules.since)
            """, ALWAYS, activation, Origin.ALWAYS.name());
    }

    /**
     * Moves it to its next turn, and asks for the run of this one. Both are written, or none: a server that stops in between doesn't
     * lose a turn, and two of them don't run it twice.
     *
     * @param schedule as it was read
     * @param moment the time of this turn
     * @return the run. Empty if the flow still runs or waits, which counts as a skipped turn, or if the schedule changed meanwhile
     */
    @Transactional
    public Optional<String> take(Schedule schedule, Optional<Instant> next, String yaml, String inputs, Origin origin, ZonedDateTime moment)
    {
        int taken = this.database.update("update schedules set next_at = ? where flow = ? and is_on = 1 and since = ? and coalesce(next_at, 0) = ?",
            millis(next), schedule.flow(), schedule.since().toEpochMilli(), schedule.next().map(Instant::toEpochMilli).orElse(0L));
        if (taken == 0)
            return Optional.empty();
        var run = this.activations.askAlone(schedule.flow(), yaml, inputs, origin, moment);
        if (run.isEmpty())
            this.database.update("update schedules set skipped = skipped + 1 where flow = ?", schedule.flow());
        return run;
    }

    private static Schedule schedule(ResultSet row) throws SQLException
    {
        long next = row.getLong("next_at");
        return new Schedule(
            row.getString("flow"),
            Formats.JSON.readValue(row.getString("timing"), When.class),
            Formats.JSON.readValue(row.getString("inputs"), new TypeReference<>() {}),
            row.getLong("is_on") == 1,
            Instant.ofEpochMilli(row.getLong("since")),
            next == 0 ? Optional.empty() : Optional.of(Instant.ofEpochMilli(next)),
            row.getLong("skipped")
        );
    }

    private static Long millis(Optional<Instant> time)
    {
        return time.map(Instant::toEpochMilli).orElse(null);
    }

    private static String json(Object value)
    {
        return Formats.JSON.writeValueAsString(value);
    }
}
