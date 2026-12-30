package com.noleme.flow.connect.kafka;

import java.time.Duration;
import java.util.stream.Stream;

/**
 * How a {@link KafkaReader} reads: what it waits for, and for how long. {@link #DEFAULT} suits most flows, apart from {@code idleAfter},
 * which depends on what they do with time.
 *
 * @param idleAfter how long a partition may have nothing new before the others of its topic go on without it: what it brings later than
 *                  that comes late, and misses its matches. If topics are joined by time, that has to be longer than it takes to replace a
 *                  lost broker, and shorter than {@code Watermarks.idleAfter}. It delays the records of a topic whose partitions aren't all
 *                  busy: {@link Duration#ZERO} if time doesn't matter
 * @param kept how many records of a partition can be in memory before it isn't read until some of them are given.
 *             {@link FlowKafka#connect} has twice {@code max.poll.records}, for a partition to have some while the next ones come
 * @param hold how long a topic that has nothing holds a call. On the pipeline runtime, the other streams wait meanwhile
 * @param poll how long a poll lasts at most. A partition that has room again, or a silence that is long enough, waits for its end
 * @param pollWhenFull the same, while a partition has as many records as it can. The flow takes some of them in less than that
 * @param betweenQuestions how often to ask the brokers whether anything is left to read
 * @param betweenListings how often to look for the partitions that a topic got. The client asks the brokers every {@code metadata.max.age.ms}
 * @param drain how long a group waits for what is in progress here, when partitions are dealt again. Past {@code max.poll.interval.ms}, 5
 *              minutes by default, it goes on without
 * @param answer how long to wait for the brokers to say what is left to read
 * @param betweenTries how often to ask again about a partition that doesn't answer
 * @param giveUpAfter how long a topic waits for a partition that doesn't answer: the time for another broker to take over
 * @param betweenCommits how often what is done is committed
 * @param betweenRefreshes how often to commit again when nothing has changed, since brokers forget what is too old
 * @param lastCommit how long the last commit can take
 * @param lastPositions how long to wait for where partitions that nothing came of are, before the last commit. A broker that is lost holds
 *                      each run that ends for that long
 * @param farAhead how far ahead of the others the time of a record has to be to look wrong. Records can be out of order by less than that
 * @param onItsWay how long a record may take to come, or how late the clock of what sends it may be, if silences don't matter otherwise
 * @param betweenTimes how often {@link FlowKafka#withClock} tells the time of a topic that is quiet
 */
public record KafkaProperties(
    Duration idleAfter,
    int kept,
    Duration hold,
    Duration poll,
    Duration pollWhenFull,
    Duration betweenQuestions,
    Duration betweenListings,
    Duration drain,
    Duration answer,
    Duration betweenTries,
    Duration giveUpAfter,
    Duration betweenCommits,
    Duration betweenRefreshes,
    Duration lastCommit,
    Duration lastPositions,
    Duration farAhead,
    Duration onItsWay,
    Duration betweenTimes
) {
    public static final KafkaProperties DEFAULT = new KafkaProperties(
        Duration.ofSeconds(1),
        1000,
        Duration.ofMillis(20),
        Duration.ofMillis(20),
        Duration.ofMillis(1),
        Duration.ofMillis(20),
        Duration.ofSeconds(1),
        Duration.ofMinutes(2),
        Duration.ofSeconds(1),
        Duration.ofSeconds(1),
        Duration.ofMinutes(1),
        Duration.ofMillis(100),
        Duration.ofHours(1),
        Duration.ofSeconds(10),
        Duration.ofSeconds(1),
        Duration.ofMinutes(1),
        Duration.ofSeconds(1),
        Duration.ofSeconds(1)
    );

    public KafkaProperties
    {
        if (idleAfter.isNegative())
            throw new IllegalArgumentException("idleAfter can't be negative");
        if (kept < 1)
            throw new IllegalArgumentException("kept is 1 or more");
        if (!Stream.of(hold, poll, pollWhenFull, betweenQuestions, betweenListings, drain, answer, betweenTries, giveUpAfter, betweenCommits, betweenRefreshes, lastCommit, lastPositions, farAhead, onItsWay, betweenTimes).allMatch(time -> time.toMillis() > 0))
            throw new IllegalArgumentException("every time but idleAfter is a millisecond or more");
    }

    /** The usual ones, but for {@code idleAfter}. */
    public static KafkaProperties of(Duration idleAfter)
    {
        return new KafkaProperties(idleAfter, DEFAULT.kept, DEFAULT.hold, DEFAULT.poll, DEFAULT.pollWhenFull, DEFAULT.betweenQuestions, DEFAULT.betweenListings, DEFAULT.drain, DEFAULT.answer, DEFAULT.betweenTries, DEFAULT.giveUpAfter, DEFAULT.betweenCommits, DEFAULT.betweenRefreshes, DEFAULT.lastCommit, DEFAULT.lastPositions, DEFAULT.farAhead, DEFAULT.onItsWay, DEFAULT.betweenTimes);
    }

    KafkaProperties keeping(int records)
    {
        return new KafkaProperties(this.idleAfter, records, this.hold, this.poll, this.pollWhenFull, this.betweenQuestions, this.betweenListings, this.drain, this.answer, this.betweenTries, this.giveUpAfter, this.betweenCommits, this.betweenRefreshes, this.lastCommit, this.lastPositions, this.farAhead, this.onItsWay, this.betweenTimes);
    }
}
