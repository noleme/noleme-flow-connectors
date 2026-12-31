package com.noleme.flow.connect.module.internal.code;

import com.noleme.flow.connect.module.internal.check.CheckedFlow;
import com.noleme.flow.connect.module.internal.check.Link;
import com.noleme.flow.connect.module.internal.check.ReadyStep;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Finds the parts of a flow that nothing joins. A step that is a flow may have several itself, which what goes in or out of them joins or not.
 */
final class Parts
{
    private final CheckedFlow flow;
    private final Predicate<Link> isValue;
    private final Map<String, Method> methods;
    /* A place that leads to the first one of its part, one after the other */
    private final Map<Place, Place> former = new HashMap<>();

    private Parts(CheckedFlow flow, Predicate<Link> isValue, Map<String, Method> methods)
    {
        this.flow = flow;
        this.isValue = isValue;
        this.methods = methods;
    }

    /**
     * @param isValue whether what a link gives is a value for Java, rather than a node
     * @param methods those of the steps that are flows, by the names of the steps
     * @return the places of each, in the order of the steps
     */
    static List<List<Place>> of(CheckedFlow flow, Predicate<Link> isValue, Map<String, Method> methods)
    {
        return new Parts(flow, isValue, methods).find();
    }

    private List<List<Place>> find()
    {
        var places = this.flow.steps().keySet().stream().flatMap(this::placesOf).toList();
        this.flow.steps().forEach((name, step) -> {
            switch (step) {
                case ReadyStep.OfModule<?, ?> one -> one.needs().forEach(link -> this.join(this.from(link), new Place(name, 0)));
                case ReadyStep.OfFlow used -> used.linked().forEach((key, link) -> {
                    if (!this.isValue.test(link))
                        this.partOf(name, part -> part.inputs().contains(key)).ifPresent(to -> this.join(this.from(link), to));
                });
            }
        });
        return List.copyOf(places.stream().collect(Collectors.groupingBy(this::first, LinkedHashMap::new, Collectors.toList())).values());
    }

    private Stream<Place> placesOf(String name)
    {
        return this.methods.containsKey(name)
            ? IntStream.range(0, this.methods.get(name).parts().size()).mapToObj(i -> new Place(name, i))
            : Stream.of(new Place(name, 0));
    }

    private Place from(Link link)
    {
        return this.methods.containsKey(link.step())
            ? this.partOf(link.step(), part -> part.results().contains(link.output().name())).orElseThrow()
            : new Place(link.step(), 0)
        ;
    }

    private Optional<Place> partOf(String step, Predicate<Method.Part> isIt)
    {
        var parts = this.methods.get(step).parts();
        return IntStream.range(0, parts.size()).filter(i -> isIt.test(parts.get(i))).mapToObj(i -> new Place(step, i)).findFirst();
    }

    private void join(Place one, Place other)
    {
        var first = this.first(one);
        var second = this.first(other);
        if (!first.equals(second))
            this.former.put(second, first);
    }

    private Place first(Place place)
    {
        var one = place;
        while (this.former.containsKey(one))
            one = this.former.get(one);
        return one;
    }

    /** @param part that of the flow which the step is. 0 for any other step */
    record Place(String step, int part) {}
}
