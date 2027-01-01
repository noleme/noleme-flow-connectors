package com.noleme.flow.connect.support;

import com.noleme.flow.Concurrency;
import com.noleme.flow.Flow;
import com.noleme.flow.ParallelOptions;
import com.noleme.flow.PipelineOptions;
import com.noleme.flow.compiler.FlowRuntime;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.compiler.RunningFlow;
import com.noleme.flow.io.input.Input;
import com.noleme.flow.io.output.Output;
import com.noleme.flow.node.Node;

import java.time.InstantSource;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BiFunction;

/**
 * The runtimes that every step is tested on.
 */
public enum Runner
{
    SERIAL((clock, nodes) -> Flow.createPipeline(new PipelineOptions().withClock(clock), nodes)),
    PARALLEL((clock, nodes) -> Flow.createParallel(ParallelOptions.of(Concurrency.of(8)).withClock(clock), nodes)),
    /* Its workers pause at random before some steps, to shuffle the order in which they end */
    SHUFFLED((clock, nodes) -> Flow.createParallel(ParallelOptions.of(Concurrency.Strategy.UNBOUNDED, Runner::pausing).withClock(clock), nodes)),
    ;

    private final BiFunction<InstantSource, Node[], FlowRuntime> compiler;

    Runner(BiFunction<InstantSource, Node[], FlowRuntime> compiler)
    {
        this.compiler = compiler;
    }

    public Output run(Node... nodes) throws RunException
    {
        return this.run(Input.empty(), nodes);
    }

    public Output run(Input input, Node... nodes) throws RunException
    {
        return this.compiler.apply(InstantSource.system(), nodes).run(input);
    }

    /**
     * @param clock tells for how long a stream has been quiet, which a slow machine then has no part in
     */
    public Output run(InstantSource clock, Node... nodes) throws RunException
    {
        return this.compiler.apply(clock, nodes).run();
    }

    /** Without waiting for its end. */
    public RunningFlow start(Node... nodes)
    {
        return this.compiler.apply(InstantSource.system(), nodes).start();
    }

    private static ExecutorService pausing()
    {
        /* Nothing shuts it down: its threads end by themselves, or each run would leave eight of them */
        return new ThreadPoolExecutor(8, 8, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), Thread.ofPlatform().daemon().factory()) {
            {
                this.allowCoreThreadTimeOut(true);
            }

            @Override
            protected void beforeExecute(Thread thread, Runnable task)
            {
                var random = ThreadLocalRandom.current();
                if (random.nextInt(3) == 0)
                    LockSupport.parkNanos(random.nextLong(1_000_000));
            }
        };
    }
}
