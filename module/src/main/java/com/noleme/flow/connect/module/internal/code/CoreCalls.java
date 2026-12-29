package com.noleme.flow.connect.module.internal.code;

import com.noleme.flow.Flow;
import com.noleme.flow.Watermarks;
import com.noleme.flow.Window;
import com.noleme.flow.connect.module.internal.code.JavaValues.Argument;
import com.noleme.flow.connect.module.internal.core.CoreModule;
import com.noleme.flow.connect.module.step.FlowAddMatches;
import com.noleme.flow.connect.module.step.FlowMergeItems;
import com.noleme.flow.connect.module.step.FlowMergeLatest;
import com.noleme.flow.connect.module.step.FlowReadKey;
import com.noleme.flow.connect.module.step.FlowReadTime;
import com.noleme.flow.connect.module.step.FlowShowFirst;
import com.noleme.flow.interruption.InterruptionException;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Writes the calls of the steps of the module {@code flow} that aren't classes: they are what noleme-flow does itself.
 */
final class CoreCalls
{
    private final JavaTypes types;
    private final JavaValues values;
    private final Calls calls;

    /** @param values for the settings of the step */
    CoreCalls(JavaTypes types, JavaValues values)
    {
        this.types = types;
        this.values = values;
        this.calls = new Calls(types);
    }

    Given of(String type, Record settings, List<Source> from)
    {
        return switch (settings) {
            case CoreModule.Text(var text) -> this.value("() -> " + this.values.of(text, String.class, "text"), String.class);
            case CoreModule.Number(var number) -> this.value("() -> " + this.values.of(number, BigDecimal.class, "number"), BigDecimal.class);
            case CoreModule.Date(var date) -> this.value("() -> " + this.values.of(date, LocalDate.class, "date"), LocalDate.class);
            case CoreModule.Many(var items) -> {
                var list = this.types.generic(Collection.class, List.of(JavaTypes.OBJECT));
                yield Given.value(Chain.of(this.types.name(Flow.class) + ".<" + list.text() + ">from(() -> " + this.values.ofAny(items, List.class, "items") + ")"), list);
            }
            case CoreModule.Fallback(var value) -> this.orElse(from.getFirst(), value);
            case CoreModule.Time(var field, var late) -> Given.value(from.getFirst().chain().then(".timed(" + this.reader(FlowReadTime.class, field, "field") + ", " + this.types.name(Watermarks.class) + ".bounded(" + this.values.of(late, Duration.class, "late") + "))"), from.getFirst().type());
            case CoreModule.Streams streams -> this.joined(from.getFirst(), from.getLast(), streams);
            case CoreModule.Sample(var name, var last) -> new Given(from.getFirst().chain().then(".sink(" + JavaValues.make(this.types, FlowShowFirst.class, List.of(
                new Argument("name", this.values.of(name, String.class, "name")), new Argument("first", this.values.of(last, int.class, "last"))
            )) + ")"), new LinkedHashMap<>());
            case CoreModule.Condition(var when) -> Given.value(from.getFirst().chain().then(".join(" + this.calls.cast(from.getLast(), this.types.of(Boolean.class)).write() + ", (value, condition) -> {\n"
                + "    if (" + (when ? "" : "!") + "condition)\n"
                + "        throw " + this.types.name(InterruptionException.class) + ".interrupt();\n"
                + "    return value;\n})"), from.getFirst().type());
            default -> switch (type) {
                case "flow.wait-for" -> Given.value(from.getFirst().chain().then(".waitFor(" + from.getLast().chain().write() + ")"), from.getFirst().type());
                case "flow.or" -> this.or(from.getFirst(), from.getLast());
                case "flow.all" -> Given.value(from.getFirst().chain().then(".accumulate()"), this.types.generic(Collection.class, List.of(from.getFirst().type())));
                case "flow.count" -> Given.value(from.getFirst().chain().then(".accumulate(" + this.types.name(Collection.class) + "::size)"), this.types.of(Integer.class));
                default -> throw new IllegalArgumentException("is a " + type + ", which can't be written in Java yet");
            };
        };
    }

    private Given joined(Source items, Source others, CoreModule.Streams streams)
    {
        var window = this.types.name(Window.class) + ".within(" + this.values.of(streams.within(), Duration.class, "within") + ", " + others.chain().write() + ")";
        var on = this.reader(FlowReadKey.class, streams.on(), "on");
        var keys = ".on(" + on + ", " + streams.otherOn().map(other -> this.reader(FlowReadKey.class, other, "otherOn")).orElse(on) + "), ";
        return Given.value(items.chain().then(".join(" + window + switch (streams.which()) {
            case EACH -> keys + this.merger(FlowMergeItems.class);
            case LATEST -> ".latest()" + keys + this.merger(FlowMergeLatest.class);
            case ALL -> ".all()" + keys + this.merger(FlowAddMatches.class);
        } + ")"), this.types.of(JsonNode.class));
    }

    /** What reads a field of the items. */
    private String reader(Class<?> type, String field, String setting)
    {
        return JavaValues.make(this.types, type, List.of(new Argument("field", this.values.of(field, String.class, setting))));
    }

    private String merger(Class<?> type)
    {
        return JavaValues.make(this.types, type, List.of());
    }

    private Given or(Source first, Source second)
    {
        var type = first.type().text().equals(second.type().text()) ? first.type() : JavaTypes.OBJECT;
        return Given.value(this.calls.cast(first, type).then(".or(" + this.calls.cast(second, type).write() + ")"), type);
    }

    private Given orElse(Source source, Object value)
    {
        var type = value != null && value.getClass() == source.type().raw() ? source.type() : JavaTypes.OBJECT;
        return Given.value(this.calls.cast(source, type).then(".orElse(() -> " + this.values.ofAny(value, type.raw(), "value") + ")"), type);
    }

    private Given value(String extractor, Class<?> type)
    {
        return Given.value(Chain.of(this.types.name(Flow.class) + ".from(" + extractor + ")"), this.types.of(type));
    }
}
