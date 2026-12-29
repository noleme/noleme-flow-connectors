package com.noleme.flow.connect.module.internal.settings;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.settings.InputsOf;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.connect.module.settings.Multiline;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One of several settings: a component of a record, or a parameter of the constructor of a step.
 *
 * @param name what Java calls it
 * @param from where its annotations are
 * @param usual its value in the {@link #DEFAULT} instance of its record, if there is one
 */
public record Setting(String name, Type type, List<AnnotatedElement> from, Optional<Object> usual)
{
    /** The constant of a record that has the usual value of all its settings. */
    public static final String DEFAULT = "DEFAULT";

    public static List<Setting> of(Class<?> record)
    {
        var usual = usualOf(record);
        return Arrays.stream(record.getRecordComponents())
            /* An annotation goes to what its targets are: not all of them can be on a component */
            .map(component -> new Setting(component.getName(), component.getGenericType(), List.of(component, component.getAccessor()), usual.map(one -> valueOf(one, component))))
            .toList()
        ;
    }

    public static Setting of(Parameter parameter)
    {
        return new Setting(parameter.getName(), parameter.getParameterizedType(), List.of(parameter), Optional.empty());
    }

    /** What a record is when nothing else is told: its public constant {@link #DEFAULT}. */
    public static Optional<Record> usualOf(Class<?> record)
    {
        return Arrays.stream(record.getFields()).filter(field -> field.getName().equals(DEFAULT) && field.getType() == record && Modifier.isStatic(field.getModifiers())).findFirst().map(field -> {
            try {
                return (Record) field.get(null);
            }
            catch (IllegalAccessException e) {
                throw new IllegalArgumentException(record.getName() + " isn't public, and its settings are read from " + DEFAULT, e);
            }
        });
    }

    public static Object valueOf(Record record, RecordComponent component)
    {
        try {
            return component.getAccessor().invoke(record);
        }
        catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException("has settings that can't be read: " + component.getName(), e);
        }
    }

    /** Those of a record that is marked {@link JsonUnwrapped}: several steps can share it. Otherwise itself. */
    public List<Setting> unwrapped()
    {
        return this.isUnwrapped() ? of((Class<?>) this.type) : List.of(this);
    }

    public boolean isUnwrapped()
    {
        return this.told(JsonUnwrapped.class).isPresent();
    }

    /** What a file calls it: the value of its {@link JsonProperty}, for what Java can't name. */
    public String inFiles()
    {
        return this.told(JsonProperty.class).map(JsonProperty::value).filter(value -> !value.isEmpty()).orElse(this.name);
    }

    /** What is in it, for one that may be left out. */
    public Optional<Type> optional()
    {
        return this.type instanceof ParameterizedType generic && generic.getRawType() == Optional.class
            ? Optional.of(generic.getActualTypeArguments()[0])
            : Optional.empty()
        ;
    }

    /**
     * What it is when a file leaves it out.
     *
     * @throws IllegalArgumentException if it isn't a value of its type
     */
    Optional<JsonNode> byDefault()
    {
        var written = this.told(JsonProperty.class).map(JsonProperty::defaultValue).filter(value -> !value.isEmpty());
        if (written.isEmpty())
            return this.usual.flatMap(value -> value instanceof Optional<?> maybe ? maybe : Optional.of(value)).map(Formats.JSON::valueToTree);
        try {
            var value = Schemas.isWrittenAsText(this.type) ? JsonNodeFactory.instance.stringNode(written.get()) : Formats.JSON.readTree(written.get());
            Formats.JSON.treeToValue(value, Formats.JSON.constructType(this.type));
            return Optional.of(value);
        }
        catch (JacksonException e) {
            throw new IllegalArgumentException(this.name + ": " + written.get() + " can't be its default", e);
        }
    }

    Optional<String> description()
    {
        return this.told(JsonPropertyDescription.class).map(JsonPropertyDescription::value);
    }

    Optional<Limits> limits()
    {
        return this.told(Limits.class);
    }

    /** Those whose inputs it has, for a parameter that isn't a setting itself. */
    public List<String> inputsOf()
    {
        return this.told(InputsOf.class).map(InputsOf::value).map(List::of).orElse(List.of());
    }

    boolean isMultiline()
    {
        return this.told(Multiline.class).isPresent();
    }

    private <A extends Annotation> Optional<A> told(Class<A> annotation)
    {
        return this.from.stream().map(where -> where.getAnnotation(annotation)).filter(Objects::nonNull).findFirst();
    }
}
