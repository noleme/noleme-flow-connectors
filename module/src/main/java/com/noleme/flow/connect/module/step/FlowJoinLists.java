package com.noleme.flow.connect.module.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.connect.module.settings.Limits;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Joins two lists. Items that are put together are JSON, and the others stay what they are.
 *
 * @param on for what compares items
 */
public record FlowJoinLists<I extends Collection<?>, J extends Collection<?>>(
    @JsonPropertyDescription("`KEYED` merges items with the same key. `KEYED_LEFT` also keeps unmatched items of the first list. `EXCEPT` keeps only the unmatched ones. `CONCATENATE` puts one list after the other. `ZIP` pairs items by position. `CROSS` pairs every item with every other")
    How how,
    @JsonPropertyDescription("The field to match on, for `KEYED`, `KEYED_LEFT` and `EXCEPT`") Optional<String> on,
    @JsonPropertyDescription("The name of this field in the other list, if it differs") Optional<String> otherOn,
    @JsonPropertyDescription("The maximum number of pairs, for `CROSS`: they are all in memory") @JsonProperty(defaultValue = "1000000") @Limits(min = 1) int most
) implements BiTransformer<I, J, Collection<Object>>
{
    public enum How { KEYED, KEYED_LEFT, EXCEPT, CONCATENATE, ZIP, CROSS }

    public FlowJoinLists
    {
        boolean isKeyed = switch (how) {
            case KEYED, KEYED_LEFT, EXCEPT -> true;
            case CONCATENATE, ZIP, CROSS -> false;
        };
        if (isKeyed && on.isEmpty())
            throw new IllegalArgumentException(how + " needs a field to compare: on");
        if (!isKeyed && (on.isPresent() || otherOn.isPresent()))
            throw new IllegalArgumentException(how + " compares nothing: on is for KEYED, KEYED_LEFT and EXCEPT");
    }

    @Override
    public Collection<Object> transform(I items, J others)
    {
        return switch (this.how) {
            case KEYED, KEYED_LEFT, EXCEPT -> this.matched(items, ByKey.of(others, this.otherOn.or(() -> this.on).orElseThrow()));
            case CONCATENATE -> Stream.<Object>concat(items.stream(), others.stream()).toList();
            case ZIP -> zipped(List.copyOf(items), List.copyOf(others));
            case CROSS -> crossed(items, others);
        };
    }

    private List<Object> matched(Collection<?> items, ByKey others)
    {
        var name = this.on.orElseThrow();
        ByKey.requireKey(items, name);
        List<Object> matched = new ArrayList<>();
        for (Object item : items)
        {
            var fields = Items.fields(item);
            var found = others.of(fields, name);
            if (this.how != How.EXCEPT)
                found.forEach(other -> matched.add(Items.merged(fields, other)));
            if (this.how != How.KEYED && found.isEmpty())
                matched.add(item);
        }
        return List.copyOf(matched);
    }

    private static List<Object> zipped(List<?> items, List<?> others)
    {
        if (items.size() != others.size())
            throw new IllegalArgumentException("there are " + items.size() + " items, and " + others.size() + " others: which one goes with which?");
        return IntStream.range(0, items.size()).<Object>mapToObj(i -> Items.merged(Items.fields(items.get(i)), Items.fields(others.get(i)))).toList();
    }

    private List<Object> crossed(Collection<?> items, Collection<?> others)
    {
        if ((long) items.size() * others.size() > this.most)
            throw new IllegalArgumentException(items.size() + " items with each of " + others.size() + " others are more than " + this.most);
        var fields = others.stream().map(Items::fields).toList();
        return items.stream().map(Items::fields).<Object>flatMap(item -> fields.stream().map(other -> Items.merged(item, other))).toList();
    }
}
