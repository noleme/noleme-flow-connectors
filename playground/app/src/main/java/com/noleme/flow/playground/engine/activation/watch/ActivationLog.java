package com.noleme.flow.playground.engine.activation.watch;

import com.noleme.flow.DeadLetter;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.item.Failed;
import com.noleme.flow.connect.module.run.Pace;
import com.noleme.flow.connect.module.run.StepPath;
import com.noleme.flow.connect.module.run.Watcher;
import com.noleme.flow.listener.FlowEvent;
import com.noleme.flow.listener.FlowEvent.Ending;
import com.noleme.flow.listener.FlowListener;
import com.noleme.flow.playground.engine.activation.HistoryProperties;
import com.noleme.flow.playground.engine.activation.outcome.Outcome;
import com.noleme.flow.playground.engine.activation.outcome.Outcome.Kept;
import com.noleme.flow.playground.engine.activation.outcome.Values;
import com.noleme.flow.playground.engine.activation.value.ValueStore.Room;
import com.noleme.flow.playground.engine.measure.Measures.Progress;
import com.noleme.flow.playground.engine.measure.Measures.Timing;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * What an activation tells as it goes: what is logged on its threads, how many values its steps gave, how long that took, and what
 * its samples saw.
 * It has a lock, as steps run at the same time.
 */
public final class ActivationLog implements FlowListener, Watcher
{
    private final Room room;
    /* shortcut: the first lines, so a flow that is always active tells nothing more after that, until its log is one to look back in */
    private final int most;
    private final int failuresKept;
    private final long start = System.nanoTime();
    private final Map<String, Map<String, Integer>> given = new TreeMap<>();
    private final Map<String, Timing> timings = new TreeMap<>();
    private final Map<String, Seen> samples = new TreeMap<>();
    private final Map<String, Seen> failures = new TreeMap<>();
    /* Read before each item, which the lock would slow down */
    private final Map<String, Pace> paces = new ConcurrentHashMap<>();
    private List<Line> lines = new ArrayList<>();
    private int told;

    /** @param room for each value that a sample saw */
    public ActivationLog(Room room, HistoryProperties history)
    {
        this.room = room;
        this.most = history.maxLogLines();
        this.failuresKept = history.maxFailures();
    }

    synchronized void add(String level, String step, String text)
    {
        this.told++;
        if (this.told > this.most)
            return;
        long at = (System.nanoTime() - this.start) / 1_000_000;
        this.lines.add(this.told < this.most
            ? new Line(at, level, step, text)
            : new Line(at, "WARN", "", "There are more than " + this.most + " lines: the others aren't kept")
        );
    }

    /** Empty if nothing was told since the last call. */
    public synchronized Optional<News> news()
    {
        if (this.lines.isEmpty())
            return Optional.empty();
        var news = new News(this.lines);
        this.lines = new ArrayList<>();
        return Optional.of(news);
    }

    public synchronized Progress progress()
    {
        Map<String, Map<String, Integer>> all = new TreeMap<>();
        this.given.forEach((step, outputs) -> all.put(step, Map.copyOf(outputs)));
        return new Progress(all, Map.copyOf(this.timings), Map.copyOf(this.paces));
    }

    /** What it saw up to now. What the flow collects only comes once it is over. */
    public Outcome outcome()
    {
        return this.outcome(List.of(), Map.of());
    }

    public synchronized Outcome outcome(List<Problem> problems, Map<String, Kept> results)
    {
        return new Outcome(problems, results, kept(this.samples), kept(this.failures));
    }

    private static Map<String, Kept> kept(Map<String, Seen> all)
    {
        return all.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, one -> one.getValue().kept()));
    }

    /** @param streams the steps that someone can hold back */
    public void follow(List<String> streams)
    {
        streams.forEach(step -> this.paces.put(step, Pace.GO_ON));
    }

    /** False if it has no such stream. */
    public boolean pace(String step, Pace pace)
    {
        var former = this.paces.replace(step, pace);
        if (former != null && former != pace)
            this.add("INFO", step, switch (pace) {
                case GO_ON -> "was resumed by someone";
                case WAIT -> "was paused by someone";
                case STOP -> "was ended by someone: the values that it already gave continue through the flow";
            });
        return former != null;
    }

    /** The run finishes what it took: nobody can hold its streams back any more. */
    public void ends(String why)
    {
        this.add("INFO", "", why + ": it completes what it already took");
        this.paces.values().removeIf(pace -> pace != Pace.STOP);
    }

    /** True if someone holds one of its streams back. */
    public boolean waits()
    {
        return this.paces.containsValue(Pace.WAIT);
    }

    @Override
    public Pace paceOf(String step)
    {
        return this.paces.getOrDefault(step, Pace.GO_ON);
    }

    @Override
    public void saw(String step, String name, int last, Object value)
    {
        boolean isDrawn = Values.areDrawn(value);
        this.keep(this.samples, step, name, Values.json(value, this.room), isDrawn, isDrawn ? Math.min(last, this.room.drawn()) : last);
    }

    @Override
    public void failed(String step, DeadLetter<?> letter)
    {
        this.add("WARN", step, "failed for one value, and the run continues: " + Failed.told(letter.cause()));
        this.keep(this.failures, step, step, JsonNodeFactory.instance.objectNode()
            .put("error", Failed.told(letter.cause()))
            .set("value", Values.json(letter.value(), this.room)), false, this.failuresKept);
    }

    /** @param value already in JSON: it may change, or be closed, afterwards. And that takes time, which the other steps don't wait for */
    private synchronized void keep(Map<String, Seen> all, String step, String name, JsonNode value, boolean isDrawn, int most)
    {
        all.computeIfAbsent(name, _ -> new Seen(step)).add(value, isDrawn, most);
    }

    @Override
    public void on(FlowEvent event)
    {
        if (!(event instanceof FlowEvent.StepRan ran))
            return;
        var step = StepPath.stepOf(ran.step().label()).orElse("");
        /* It is held back, and didn't work */
        if (ran.ending() == Ending.INTERRUPTED && this.paceOf(step) == Pace.WAIT)
            return;
        this.time(step, ran.took());
        if (ran.ending() == Ending.FAILED)
            this.add("ERROR", step, ran.error().map(Throwable::toString).orElse("It failed"));
        else if (ran.ending() == Ending.COMPLETED)
            ran.step().name().flatMap(StepPath::outputOf).ifPresent(output -> this.count(step, output));
    }

    private synchronized void time(String step, Duration took)
    {
        double to = (System.nanoTime() - this.start) / 1e6;
        double lasted = took.toNanos() / 1e6;
        this.timings.merge(step, new Timing(Math.max(0, to - lasted), to, lasted, lasted), Timing::and);
    }

    private synchronized void count(String step, String output)
    {
        this.given.computeIfAbsent(step, _ -> new TreeMap<>()).merge(output, 1, Integer::sum);
    }

    /**
     * @param at in milliseconds since the start
     * @param step empty if it isn't known: noleme-flow doesn't tell which one is running
     */
    public record Line(long at, String level, String step, String text) {}

    /** @param lines those since the last news */
    public record News(List<Line> lines) {}

    /** The latest values that went through one place, as JSON. */
    private static final class Seen
    {
        private final String step;
        private final Deque<JsonNode> latest = new ArrayDeque<>();
        private int howMany;
        private boolean areDrawn = true;

        private Seen(String step)
        {
            this.step = step;
        }

        private void add(JsonNode value, boolean isDrawn, int most)
        {
            this.howMany++;
            this.areDrawn &= isDrawn;
            this.latest.add(value);
            if (this.latest.size() > most)
                this.latest.remove();
        }

        private Kept kept()
        {
            return new Kept(this.step, this.howMany, JsonNodeFactory.instance.arrayNode().addAll(this.latest), this.areDrawn, false);
        }
    }
}
