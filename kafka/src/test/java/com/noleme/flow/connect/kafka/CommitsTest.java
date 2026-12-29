package com.noleme.flow.connect.kafka;

import com.noleme.flow.connect.support.Broker;
import org.apache.kafka.clients.consumer.CommitFailedException;
import org.apache.kafka.clients.consumer.RetriableCommitFailedException;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.RetriableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Without a reader nor its thread: the time is an argument.
 */
class CommitsTest
{
    private static final TopicPartition BUSY = new TopicPartition("orders", 0);
    private static final TopicPartition QUIET = new TopicPartition("orders", 1);
    private static final Set<TopicPartition> BOTH = Set.of(BUSY, QUIET);

    private final Broker broker = new Broker().topic("orders", 2);
    private Commits commits;

    private static final long REFRESH_EVERY = KafkaProperties.DEFAULT.betweenRefreshes().toMillis();

    @BeforeEach
    void start()
    {
        for (int i = 0; i < 5; i++)
        {
            this.broker.send("orders", 0, "" + i);
            this.broker.send("orders", 1, "" + i);
        }
        var consumer = this.broker.consumer();
        consumer.assign(BOTH);
        /* As a first poll does: it finds where they start */
        consumer.position(BUSY, Duration.ofSeconds(1));
        this.commits = new Commits(consumer, false, KafkaProperties.DEFAULT);
    }

    @Test
    void upToTheFirstRecordThatIsntDone()
    {
        var done = List.of(this.commits.give(BUSY, 0), this.commits.give(BUSY, 1), this.commits.give(BUSY, 2));
        done.get(1).run();
        this.commits.commit(0);
        assertEquals(0, this.broker.committed("orders", 0));
        done.get(0).run();
        this.commits.commit(1_000);
        assertEquals(2, this.broker.committed("orders", 0));
        done.get(2).run();
        this.commits.commit(2_000);
        assertEquals(3, this.broker.committed("orders", 0));
    }

    /* What came and wasn't given isn't done */
    @Test
    void aRecordThatIsOnlyInMemory()
    {
        this.commits.startAt(BUSY, 3);
        this.commits.start(BOTH);
        this.commits.commit(0);
        assertEquals(3, this.broker.committed("orders", 0));
        this.commits.startAt(BUSY, 5);
        this.commits.commitLast();
        assertEquals(3, this.broker.committed("orders", 0));
    }

    @Test
    void eachCommitHasThePartitionsWithNothingNew()
    {
        this.commits.start(BOTH);
        for (int i = 0; i < 3; i++)
        {
            this.commits.give(BUSY, i).run();
            this.commits.commit(1_000 * i);
            assertEquals(BOTH, this.broker.commits().get(i));
        }
        assertEquals(0, this.broker.committed("orders", 1));
    }

    @Test
    void onceAnHourIfNothingChanged()
    {
        this.commits.start(BOTH);
        this.commits.commit(0);
        this.commits.commit(1_000);
        this.commits.commit(REFRESH_EVERY - 1);
        assertEquals(1, this.broker.commits().size());
        this.commits.commit(REFRESH_EVERY);
        assertEquals(2, this.broker.commits().size());
        this.commits.commit(REFRESH_EVERY + 1_000);
        assertEquals(2, this.broker.commits().size());

        /* A commit that has something new counts as well */
        this.commits.give(BUSY, 0).run();
        this.commits.commit(REFRESH_EVERY + 2_000);
        this.commits.commit(2 * REFRESH_EVERY);
        assertEquals(3, this.broker.commits().size());

        this.commits.commitLast();
        assertEquals(3, this.broker.commits().size());
    }

    /* The others don't wait for it, and it's counted once it answers */
    @Test
    void aPartitionThatDoesntAnswer()
    {
        this.broker.lose("orders", 1, true);
        this.commits.start(BOTH);
        this.commits.commit(0);
        assertEquals(List.of(Set.of(BUSY)), this.broker.commits());
        assertEquals(Duration.ZERO, this.broker.waited());

        this.broker.lose("orders", 1, false);
        this.commits.start(BOTH);
        this.commits.commit(1_000);
        assertEquals(List.of(Set.of(BUSY), BOTH), this.broker.commits());
    }

    @Test
    void aCommitThatFails()
    {
        this.commits.start(BOTH);
        this.broker.refuseCommits(1);
        this.commits.commit(0);
        this.commits.commit(1);
        assertEquals(0, this.broker.commits().size());
        this.commits.commit(1_000);
        assertEquals(1, this.broker.commits().size());

        this.commits.give(BUSY, 0).run();
        this.broker.refuseCommits(1, new KafkaException("not allowed"));
        this.commits.commit(2_000);
        var failure = assertThrows(IllegalStateException.class, () -> this.commits.commit(3_000));
        assertEquals("not allowed", failure.getCause().getMessage());
    }

    /* Nothing sends it again */
    @Test
    void aLastCommitThatFails()
    {
        this.commits.give(BUSY, 0).run();
        this.broker.refuseCommits(1);
        assertThrows(RetriableException.class, () -> this.commits.commitLast());

        /* Another instance reads them again */
        var shared = new Commits(this.broker.consumer(), true, KafkaProperties.DEFAULT);
        shared.give(BUSY, 0).run();
        for (var refusal : List.of(new RetriableCommitFailedException("made up"), new CommitFailedException("made up")))
        {
            this.broker.refuseCommits(1, refusal);
            shared.commitLast();
        }
        this.broker.refuseCommits(1, new CommitFailedException("made up"));
        shared.commit(0);
        shared.commit(1_000);
        shared.give(BUSY, 1).run();
        this.broker.refuseCommits(1, new KafkaException("not allowed"));
        assertThrows(KafkaException.class, shared::commitLast);
    }

    /* The group took the partition back, and gave it again: what was given before is given again */
    @Test
    void aPartitionThatComesBack()
    {
        var before = this.commits.give(BUSY, 0);
        this.commits.forget();
        this.commits.give(BUSY, 0);
        before.run();
        this.commits.commit(0);
        assertEquals(0, this.broker.committed("orders", 0));
        this.commits.forget();
        this.commits.commitLast();
        assertEquals(1, this.broker.commits().size());
    }
}
