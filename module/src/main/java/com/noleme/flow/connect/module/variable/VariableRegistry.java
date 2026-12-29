package com.noleme.flow.connect.module.variable;

import com.noleme.flow.connect.module.description.VariableDescription;
import com.noleme.flow.connect.module.internal.settings.Schemas;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.SequencedMap;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The variables that flows can use, by name.
 */
public final class VariableRegistry
{
    private final SequencedMap<String, VariableProvider> all;

    private static final Pattern NAME = Pattern.compile("[A-Za-z][\\w-]*(\\.[\\w-]+)*");
    private static final Set<Class<?>> VALUES = Set.of(String.class, BigDecimal.class, LocalDate.class);

    /**
     * @throws IllegalArgumentException if two have the same name, if one has a name that can't be written, or an example that isn't of a class
     *                                  that settings take
     */
    public VariableRegistry(List<VariableProvider> variables)
    {
        SequencedMap<String, VariableProvider> all = new LinkedHashMap<>();
        for (var variable : variables)
        {
            if (!NAME.matcher(variable.name()).matches())
                throw new IllegalArgumentException("a variable can't be named " + variable.name() + ": it takes words with dots between them, as in shop.season");
            if (!VALUES.contains(variable.example().getClass()))
                throw new IllegalArgumentException("the variable " + variable.name() + " is a " + variable.example().getClass().getSimpleName() + ": it can be a String, a BigDecimal or a LocalDate");
            if (all.put(variable.name(), variable) != null)
                throw new IllegalArgumentException("two variables are named " + variable.name());
        }
        this.all = Collections.unmodifiableSequencedMap(all);
    }

    public SequencedMap<String, VariableProvider> all()
    {
        return this.all;
    }

    /** What a UI needs to offer them. */
    public List<VariableDescription> describe()
    {
        return this.all.values().stream().map(one -> new VariableDescription(one.name(), one.description(), Schemas.of(one.example().getClass()), one.example().toString())).toList();
    }

    /**
     * Puts them in a text that isn't a setting, such as what a schedule gives an input.
     *
     * @throws IllegalStateException if that run has no value for one of them
     */
    public String fill(String text, RunContext run)
    {
        var filled = text;
        for (var variable : this.all.values())
        {
            var written = "${" + variable.name() + "}";
            if (filled.contains(written))
                filled = filled.replace(written, valueOf(variable, run));
        }
        return filled;
    }

    private static String valueOf(VariableProvider variable, RunContext run)
    {
        var value = variable.valueFor(run).orElseThrow(() -> new IllegalStateException("there is no value for ${" + variable.name() + "}"));
        return value instanceof BigDecimal number ? number.toPlainString() : value.toString();
    }
}
