package com.noleme.flow.connect.commons.slice;

import com.noleme.flow.FlowOut;
import com.noleme.flow.Window;
import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.slice.Slice;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;

/**
 * Writes a content per hour, or per any other duration, from a stream that is {@code timed}, and gives where it went. It is
 * written once the hour is over.
 * <p>
 * A run that reads a topic again from where the last one stopped may give an hour a second time, with only some of its items:
 * {@code write} has to leave what is there, as {@code FlowS3.writeIfAbsent(client)} does. {@code FlowFile.write()} replaces it,
 * which is right for a source that each run reads whole, such as a file.
 *
 * @param <T> the items
 * @param <L> where a content goes, e.g. a {@code Path}
 */
public final class CommonsWriteWindows<T, L> extends Slice<FlowOut<T>, FlowOut<L>>
{
    private final Duration duration;
    private final Transformer<Collection<T>, byte[]> encode;
    private final Transformer<Instant, L> target;
    private final BiTransformer<byte[], L, L> write;

    private record Closed<T>(Instant start, Collection<T> items) {}

    /**
     * @param encode makes the content, e.g. {@code FlowJson.write()}
     * @param target tells where the content goes, from the start of its window
     * @param write writes the content
     */
    public CommonsWriteWindows(
        Duration duration,
        Transformer<Collection<T>, byte[]> encode,
        Transformer<Instant, L> target,
        BiTransformer<byte[], L, L> write
    )
    {
        super("write windows");
        this.duration = duration;
        this.encode = encode;
        this.target = target;
        this.write = write;
    }

    @Override
    protected FlowOut<L> define(FlowOut<T> items)
    {
        var windows = items.accumulate(Window.tumbling(this.duration), Closed<T>::new);

        return windows
            .pipe(window -> this.encode.transform(window.items()))
            .join(windows.pipe(window -> this.target.transform(window.start())), this.write)
        ;
    }
}
