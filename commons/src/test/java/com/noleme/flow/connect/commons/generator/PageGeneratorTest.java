package com.noleme.flow.connect.commons.generator;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PageGeneratorTest
{
    private static final Map<String, Page> PAGES = Map.of(
        "first", new Page(List.of(1, 2), Optional.of("empty")),
        "empty", new Page(List.of(), Optional.of("last")),
        "last", new Page(List.of(3), Optional.empty())
    );

    @ParameterizedTest @EnumSource
    void everyPageOnce(Runner runner) throws Exception
    {
        var fetched = new CopyOnWriteArrayList<String>();
        var items = Flow.stream(() -> new PageGenerator<>("first", name -> {
                fetched.add(name);
                return PAGES.get(name);
            }, Page::next))
            .stream(page -> new IterableGenerator<>(page.items())).setMaxParallelism(4)
            .accumulate((Collection<Integer> all) -> List.copyOf(all))
            .accumulate((Collection<List<Integer>> all) -> all.stream().flatMap(Collection::stream).toList())
            .collect()
        ;
        assertEquals(List.of(1, 2, 3), runner.run(items).get(items));
        assertEquals(List.of("first", "empty", "last"), fetched);
    }

    @ParameterizedTest @EnumSource
    void aPageThatFails(Runner runner) throws Exception
    {
        var requests = new AtomicInteger();
        var pages = Flow.stream(() -> new PageGenerator<>("first", name -> {
                if (requests.incrementAndGet() == 2)
                    throw new IOException("refused");
                return PAGES.get(name);
            }, Page::next))
            .accumulate(Collection::size)
            .collect()
        ;
        assertEquals("refused", assertThrows(RunException.class, () -> runner.run(pages)).getCause().getMessage());
        assertEquals(3, runner.run(pages).get(pages));
    }

    private record Page(List<Integer> items, Optional<String> next) {}
}
