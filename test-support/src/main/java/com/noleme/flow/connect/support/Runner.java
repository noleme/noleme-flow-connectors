package com.noleme.flow.connect.support;

import com.noleme.flow.Concurrency;
import com.noleme.flow.Flow;
import com.noleme.flow.ParallelOptions;
import com.noleme.flow.compiler.FlowRuntime;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.io.input.Input;
import com.noleme.flow.io.output.Output;
import com.noleme.flow.node.Node;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Function;

/**
 * The runtimes that every step is tested on.
 */
public enum Runner
{
    SERIAL(Flow::createPipeline),
    PARALLEL(nodes -> Flow.createParallel(Concurrency.of(8), nodes)),
    /* Its workers pause at random before some steps, to shuffle the order in which they end */
    SHUFFLED(nodes -> Flow.createParallel(ParallelOptions.of(Concurrency.Strategy.UNBOUNDED, Runner::pausing), nodes)),
    ;

    private final Function<Node[], FlowRuntime> compiler;

    Runner(Function<Node[], FlowRuntime> compiler)
    {
        this.compiler = compiler;
    }

    public Output run(Node... nodes) throws RunException
    {
        return this.run(Input.empty(), nodes);
    }

    public Output run(Input input, Node... nodes) throws RunException
    {
        return this.compiler.apply(nodes).run(input);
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
