package com.noleme.flow.playground.engine.endpoint;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Scheduler;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.graph.Checked;
import com.noleme.flow.connect.module.graph.OpenConnections;
import com.noleme.flow.playground.engine.flow.Flows;
import com.noleme.flow.playground.engine.flow.Flows.Stamp;
import com.noleme.flow.playground.engine.flow.SavedFlow;
import com.noleme.flow.playground.engine.library.LibraryFinder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The flows that are called, ready to run again: checked, with their connections open. One that wasn't called for a while is forgotten, and
 * one that was saved since then is made again.
 */
final class ReadyFlows implements AutoCloseable
{
    private final Flows flows;
    private final Cache<String, Ready> ready;

    private static final Logger logger = LoggerFactory.getLogger(ReadyFlows.class);

    /** @param idle how long a flow stays after its last call */
    ReadyFlows(Flows flows, Duration idle)
    {
        this.flows = flows;
        this.ready = Caffeine.newBuilder()
            .expireAfterAccess(idle)
            /* Otherwise the connections of the last ones would stay open until the next call */
            .scheduler(Scheduler.systemScheduler())
            .<String, Ready>removalListener((_, former, _) -> former.close())
            .build()
        ;
    }

    /**
     * As it was last saved, with what it uses. The caller closes it once its run is over.
     *
     * @throws InvalidFlow with what is wrong, if it can't run
     */
    Ready of(SavedFlow flow)
    {
        var stamp = this.flows.stamp(flow);
        try {
            return this.ready.asMap().compute(flow.id(), (_, former) -> {
                var one = former != null && former.stamp.equals(stamp) ? former : this.open(flow, stamp);
                one.users.incrementAndGet();
                return one;
            });
        }
        catch (InvalidFlow e) {
            this.forget(flow.id());
            throw e;
        }
    }

    /** The next call opens its connections again. */
    void forget(String flow)
    {
        this.ready.invalidate(flow);
    }

    private Ready open(SavedFlow flow, Stamp stamp)
    {
        var checked = this.flows.read(flow.workspace(), flow.yaml());
        var problems = Endpoints.problems(this.flows, checked);
        if (!problems.isEmpty())
            throw new InvalidFlow(problems);
        return new Ready(checked, LibraryFinder.call(() -> this.flows.connect(checked)), stamp);
    }

    @Override
    public void close()
    {
        this.ready.invalidateAll();
    }

    /**
     * A flow and its connections, which close once it's forgotten and its last call is over.
     */
    static final class Ready implements AutoCloseable
    {
        private final Checked flow;
        private final OpenConnections connections;
        private final Stamp stamp;
        /* The cache is one of them */
        private final AtomicInteger users = new AtomicInteger(1);

        private Ready(Checked flow, OpenConnections connections, Stamp stamp)
        {
            this.flow = flow;
            this.connections = connections;
            this.stamp = stamp;
        }

        Checked flow()
        {
            return this.flow;
        }

        OpenConnections connections()
        {
            return this.connections;
        }

        /** Called once by each of its users. */
        @Override
        public void close()
        {
            if (this.users.decrementAndGet() > 0)
                return;
            try {
                this.connections.close();
            }
            catch (Exception e) {
                logger.warn("The connections of a flow that is called can't be closed", e);
            }
        }
    }
}
