package com.noleme.flow.connect.commons.slice;

import com.noleme.flow.FlowOut;
import com.noleme.flow.slice.Slice;

import java.io.InputStream;

/**
 * Contents that have a name, such as the files of a directory or the objects of a prefix: some slices open them, others
 * save them, and any of the first goes with any of the second.
 *
 * @param name relative to where the content comes from, with {@code /} between its parts
 * @param content open, and closed by the runtime
 */
public record Contents(FlowOut<String> name, FlowOut<InputStream> content)
{
    /**
     * Same as {@code slice.apply(this)}, in the order that the data goes.
     */
    public <O> O pipe(Slice<Contents, O> slice)
    {
        return slice.apply(this);
    }
}
