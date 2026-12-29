package com.noleme.flow.playground.engine.activation;

import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Forgets the oldest runs of each flow, from time to time: no run waits for that.
 */
@ApplicationScoped
public class ActivationCleaning
{
    private final ActivationStore store;
    private final HistoryProperties history;
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().name("old-runs").factory());

    /* At once: a run that ends in the meantime waits for them */
    private static final int BATCH = 200;
    private static final Logger logger = LoggerFactory.getLogger(ActivationCleaning.class);

    ActivationCleaning(ActivationStore store, HistoryProperties history)
    {
        this.store = store;
        this.history = history;
    }

    void started(@Observes StartupEvent event)
    {
        long every = this.history.cleaningInterval().toMillis();
        this.clock.scheduleWithFixedDelay(this::clean, every, every, TimeUnit.MILLISECONDS);
    }

    void stopping(@Observes ShutdownEvent event)
    {
        this.clock.shutdownNow();
    }

    private void clean()
    {
        try {
            for (var runs : this.store.beyond(this.history.maxRuns()))
            {
                int forgotten;
                do {
                    forgotten = this.store.keepLatest(runs, this.history.maxRuns(), BATCH);
                }
                while (forgotten == BATCH && !this.clock.isShutdown());
            }
        }
        catch (RuntimeException e) {
            /* Thrown, it would stop the next ones */
            logger.error("The oldest runs can't be forgotten: it is tried again", e);
        }
    }
}
