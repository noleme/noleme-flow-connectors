package com.noleme.flow.connect.commons.slice;

import com.noleme.flow.FlowOut;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.slice.Slice;

/**
 * Leaves out what a previous run did, that is, what has a result already. The others go on, each with where its result
 * goes.
 */
public final class CommonsSkipDone<I, O> extends Slice<FlowOut<I>, CommonsSkipDone.Todo<I, O>>
{
    private final Transformer<I, O> target;
    private final Transformer<O, Boolean> done;

    /**
     * @param source what is left to do; one that is done never gets there, so it isn't even opened
     * @param target where its result goes
     */
    public record Todo<I, O>(FlowOut<I> source, FlowOut<O> target) {}

    /**
     * @param target tells where the result of an item goes
     * @param done tells whether there is a result there, e.g. {@code Files::exists}
     */
    public CommonsSkipDone(Transformer<I, O> target, Transformer<O, Boolean> done)
    {
        super("skip done");
        this.target = target;
        this.done = done;
    }

    @Override
    protected Todo<I, O> define(FlowOut<I> items)
    {
        var target = items.pipe(this.target).interruptIf(this.done);

        return new Todo<>(items.waitFor(target), target);
    }
}
