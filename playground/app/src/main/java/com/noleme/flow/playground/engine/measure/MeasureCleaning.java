package com.noleme.flow.playground.engine.measure;

import com.noleme.flow.playground.engine.activation.HistoryProperties;
import com.noleme.flow.playground.engine.measure.store.MeasureStore;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Forgets what old runs measured, from time to time.
 */
@ApplicationScoped
public class MeasureCleaning
{
    private final MeasureStore store;
    private final Duration retention;
    private final int most;
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().name("cleaning").factory());

    private static final Duration EVERY = Duration.ofHours(1);
    private static final Logger logger = LoggerFactory.getLogger(MeasureCleaning.class);

    /** @param most how many runs of a flow the page adds up: it asks for no more than those */
    MeasureCleaning(MeasureStore store, HistoryProperties history, @ConfigProperty(name = "playground.page.metrics-sum-max-size") int most)
    {
        this.store = store;
        this.retention = history.metricsRetention();
        this.most = most;
    }

    void started(@Observes StartupEvent event)
    {
        this.clock.scheduleWithFixedDelay(this::clean, 0, EVERY.toMillis(), TimeUnit.MILLISECONDS);
    }

    void stopping(@Observes ShutdownEvent event)
    {
        this.clock.shutdownNow();
    }

    private void clean()
    {
        try {
            int forgotten = this.store.forget(Instant.now().minus(this.retention), this.most);
            if (forgotten > 0)
                logger.info("What {} runs measured is forgotten, as it was older than {}, or beyond the latest {} of its flow", forgotten, this.retention, this.most);
        }
        catch (RuntimeException e) {
            /* Thrown, it would stop the next ones */
            logger.error("What old runs measured can't be forgotten", e);
        }
    }
}
