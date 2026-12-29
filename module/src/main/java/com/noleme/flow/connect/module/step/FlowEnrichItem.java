package com.noleme.flow.connect.module.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.interruption.InterruptionException;
import tools.jackson.databind.JsonNode;

import java.util.Collection;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Adds fields to an item from the list entry that has the same key, such as a customer to each order.
 */
public final class FlowEnrichItem<I, L extends Collection<?>> implements BiTransformer<I, L, JsonNode>
{
    private final String on;
    private final String otherOn;
    private final Unmatched unmatched;
    /* The list is the same one for all the items of a stream. Two that come at once may both read it, to the same end */
    private final AtomicReference<ByKey> last = new AtomicReference<>();

    public enum Unmatched { KEEP, LEAVE_OUT }

    public FlowEnrichItem(
        @JsonPropertyDescription("The field to match on") String on,
        @JsonPropertyDescription("The name of this field in the list, if it differs") Optional<String> otherOn,
        @JsonPropertyDescription("What to do with items that have no match") @JsonProperty(defaultValue = "KEEP") Unmatched unmatched
    )
    {
        this.on = on;
        this.otherOn = otherOn.orElse(on);
        this.unmatched = unmatched;
    }

    @Override
    public JsonNode transform(I item, L all)
    {
        var others = this.last.updateAndGet(read -> read != null && read.all() == all ? read : ByKey.of(all, this.otherOn));
        var fields = Items.fields(item);
        var found = others.of(fields, this.on);
        if (found.size() > 1)
            throw new IllegalArgumentException(found.size() + " items of the list have the " + this.on + " of " + fields + ", and it can only take one");
        if (found.isEmpty() && this.unmatched == Unmatched.LEAVE_OUT)
            throw InterruptionException.interrupt();
        return found.isEmpty() ? fields : Items.merged(fields, found.getFirst());
    }
}
