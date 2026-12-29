package com.noleme.flow.connect.module.internal.code;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What makes a node, as a person writes it: each call after the one before.
 *
 * @param calls each with its point, such as {@code .pipe(new CommonsGunzip())}
 */
record Chain(String start, List<String> calls)
{
    static Chain of(String start)
    {
        return new Chain(start, List.of());
    }

    Chain then(String call)
    {
        return new Chain(this.start, Stream.concat(this.calls.stream(), Stream.of(call)).toList());
    }

    /** What is said of the last call, on its line. */
    Chain with(String more)
    {
        return this.calls.isEmpty()
            ? Chain.of(this.start + more)
            : new Chain(this.start, Stream.concat(this.calls.stream().limit(this.calls.size() - 1), Stream.of(this.calls.getLast() + more)).toList())
        ;
    }

    /** One call is on the same line, and more are on theirs. */
    String write()
    {
        return this.calls.size() <= 1
            ? this.start + String.join("", this.calls)
            : this.start + this.calls.stream().map(call -> "\n" + JavaValues.indented(call)).collect(Collectors.joining())
        ;
    }
}
