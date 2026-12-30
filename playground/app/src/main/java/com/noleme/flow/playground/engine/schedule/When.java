package com.noleme.flow.playground.engine.schedule;

import com.cronutils.model.CronType;
import com.cronutils.model.definition.CronDefinitionBuilder;
import com.cronutils.model.time.ExecutionTime;
import com.cronutils.parser.CronParser;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeInfo.Id;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * When a flow runs by itself: at turns, or all the time.
 */
@JsonTypeInfo(use = Id.NAME, property = "kind")
@JsonSubTypes({@Type(value = When.Cron.class, name = "cron"), @Type(value = When.Every.class, name = "every"), @Type(value = When.Always.class, name = "always")})
public sealed interface When
{
    /** The turn that comes after that time, which is another turn for one that counts from it. Always active, it has none. */
    default Optional<Instant> after(Instant time)
    {
        return switch (this) {
            case Cron cron -> cron.turnAfter(time);
            case Every every -> Optional.of(time.plus(every.between()));
            case Always _ -> Optional.empty();
        };
    }

    /** The latest turn that has come, given one that has: some were missed if it isn't the same. */
    default Instant last(Instant turn, Instant now)
    {
        return switch (this) {
            case Cron cron -> cron.lastTurn(turn, now);
            case Every every -> turn.plus(every.between().multipliedBy(Duration.between(turn, now).dividedBy(every.between())));
            case Always _ -> now;
        };
    }

    /** The one that tells which day a turn is. */
    default ZoneId dayIn()
    {
        return switch (this) {
            case Cron cron -> ZoneId.of(cron.zone());
            case Every _, Always _ -> ZoneId.systemDefault();
        };
    }

    /** The five fields of a crontab, on the clock of that zone, or of this machine without one. */
    record Cron(String expression, String zone) implements When
    {
        private static final CronParser PARSER = new CronParser(CronDefinitionBuilder.instanceDefinitionFor(CronType.UNIX));

        public Cron
        {
            expression = expression == null ? "" : expression.strip();
            zone = zone == null ? ZoneId.systemDefault().getId() : zone;
            try {
                ZoneId.of(zone);
            }
            catch (DateTimeException _) {
                throw new IllegalArgumentException("There is no time zone " + zone);
            }
            if (turnAfter(times(expression), Instant.now(), ZoneId.of(zone)).isEmpty())
                throw new IllegalArgumentException("The cron expression " + expression + " never matches any time");
        }

        private static ExecutionTime times(String expression)
        {
            try {
                return ExecutionTime.forCron(PARSER.parse(expression));
            }
            catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("\"" + expression + "\" isn't a cron expression, such as 0 2 * * *: " + e.getMessage());
            }
        }

        private Optional<Instant> turnAfter(Instant time)
        {
            return turnAfter(times(this.expression), time, ZoneId.of(this.zone));
        }

        /** One that the clock jumps over, when it goes forward for the summer, comes right after the jump: a day isn't lost. */
        private static Optional<Instant> turnAfter(ExecutionTime times, Instant time, ZoneId zone)
        {
            var from = time.atZone(zone);
            var asIfItNeverJumped = times.nextExecution(from.toLocalDateTime().atZone(ZoneOffset.UTC)).map(at -> at.toLocalDateTime().atZone(zone)).filter(at -> at.isAfter(from));
            return Stream.of(times.nextExecution(from), asIfItNeverJumped).flatMap(Optional::stream).map(at -> at.toInstant()).min(Comparator.naturalOrder());
        }

        private Instant lastTurn(Instant turn, Instant now)
        {
            var last = times(this.expression).lastExecution(now.atZone(ZoneId.of(this.zone))).map(at -> at.toInstant()).filter(turn::isBefore).orElse(turn);
            for (var next = this.turnAfter(last); next.isPresent() && !next.get().isAfter(now); next = this.turnAfter(last))
                last = next.get();
            return last;
        }
    }

    /** Counted from the turn before, and not from the end of its run. */
    record Every(int many, Unit unit) implements When
    {
        public Every
        {
            Objects.requireNonNull(unit, "unit cannot be null");
            if (many < 1)
                throw new IllegalArgumentException("It can't run every " + many + " " + unit.name().toLowerCase(Locale.ROOT) + ": the minimum is 1");
        }

        private Duration between()
        {
            return ChronoUnit.valueOf(this.unit.name()).getDuration().multipliedBy(this.many);
        }

        /** A day is always 24 hours. */
        public enum Unit { SECONDS, MINUTES, HOURS, DAYS, WEEKS }
    }

    /** One run, that starts again whenever it ends. */
    record Always() implements When {}
}
