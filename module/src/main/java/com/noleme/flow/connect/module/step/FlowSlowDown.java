package com.noleme.flow.connect.module.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;

import java.time.Duration;

/**
 * Waits before passing each value on, to watch a run step by step.
 */
public record FlowSlowDown<I>(@JsonPropertyDescription("The pause after each value, such as `PT0.2S`") Duration each) implements Transformer<I, I>
{
    @Override
    public I transform(I passing) throws InterruptedException
    {
        Thread.sleep(this.each);
        return passing;
    }
}
