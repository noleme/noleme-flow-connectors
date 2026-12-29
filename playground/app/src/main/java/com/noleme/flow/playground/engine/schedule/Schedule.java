package com.noleme.flow.playground.engine.schedule;

import com.noleme.flow.connect.module.variable.RunContext;
import com.noleme.flow.connect.module.variable.VariableRegistry;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * What makes a flow run by itself, as it was last saved.
 *
 * @param inputs for each run, as someone types them. {@code ${today}}, {@code ${yesterday}} and the variables are told by the turn
 * @param isOn false if someone holds it
 * @param since when it was set as it is
 * @param next its next turn. It has none if it's off, or always active
 * @param skipped how many turns came while the flow was still running
 */
public record Schedule(String flow, When when, Map<String, String> inputs, boolean isOn, Instant since, Optional<Instant> next, long skipped)
{
    public Schedule
    {
        inputs = Map.copyOf(inputs);
    }

    public boolean isAlwaysActive()
    {
        return this.isOn && this.when instanceof When.Always;
    }

    /** What a run is given at that turn, even if it starts later. */
    public Map<String, String> inputsAt(RunContext turn, VariableRegistry variables)
    {
        var day = turn.at().toLocalDate();
        Map<String, String> all = new LinkedHashMap<>();
        this.inputs.forEach((key, value) -> all.put(key, variables.fill(value.replace("${today}", day.toString()).replace("${yesterday}", day.minusDays(1).toString()), turn)));
        return all;
    }
}
