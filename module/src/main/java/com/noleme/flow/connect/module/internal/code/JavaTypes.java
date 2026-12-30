package com.noleme.flow.connect.module.internal.code;

import com.noleme.flow.connect.module.internal.step.StepClass;

import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Writes types by their simple names, and the imports that they need.
 */
final class JavaTypes
{
    /* By simple name. Another class of the same name is written whole */
    private final Map<String, String> known = new TreeMap<>();

    /** The class of what a flow gives, in the one of the flow. */
    static final String RESULTS = "Results";
    static final Written OBJECT = new Written(Object.class, "Object");
    static final Written STRING = new Written(String.class, "String");

    /** @param own the class that is written, whose name no import can take */
    JavaTypes(String own)
    {
        this.known.put(own, own);
        this.known.put(RESULTS, RESULTS);
    }

    /**
     * A class that is written too, beside that of the flow.
     *
     * @return its name, or that with a number if something else has it
     */
    String own(String name)
    {
        var own = Stream.concat(Stream.of(name), IntStream.iterate(2, i -> i + 1).mapToObj(i -> name + i)).filter(one -> !this.known.containsKey(one)).findFirst().orElseThrow();
        this.known.put(own, own);
        return own;
    }

    Written of(Class<?> type)
    {
        return new Written(type, this.name(type));
    }

    /**
     * @param variables what is known of those of its class
     */
    Written of(Type type, Map<TypeVariable<?>, Written> variables)
    {
        return switch (type) {
            case TypeVariable<?> any when variables.containsKey(any) -> variables.get(any);
            case TypeVariable<?> any -> this.of(any.getBounds()[0], variables);
            case ParameterizedType generic -> this.generic(StepClass.raw(generic), Arrays.stream(generic.getActualTypeArguments()).map(one -> this.of(one, variables)).toList());
            case WildcardType any when any.getUpperBounds()[0] == Object.class -> new Written(Object.class, "?");
            case WildcardType any -> new Written(StepClass.raw(any), "? extends " + this.of(any.getUpperBounds()[0], variables).text());
            case GenericArrayType _ -> throw new IllegalArgumentException("has an array of a generic type, which can't be written in Java yet");
            default -> this.of(StepClass.raw(type));
        };
    }

    Written generic(Class<?> raw, List<Written> of)
    {
        return new Written(raw, this.name(raw) + of.stream().map(Written::text).collect(Collectors.joining(", ", "<", ">")), of);
    }

    String name(Class<?> type)
    {
        if (type.isArray())
            return this.name(type.getComponentType()) + "[]";
        if (type.isPrimitive())
            return type.getName();
        if (!Modifier.isPublic(type.getModifiers()))
            throw new IllegalArgumentException("takes a " + type.getSimpleName() + ", which isn't public, so Java can't be written with it");
        if (type.isMemberClass())
            return this.name(type.getDeclaringClass()) + "." + type.getSimpleName();
        if (type.getPackageName().equals("java.lang"))
            return type.getSimpleName();
        return this.known.computeIfAbsent(type.getSimpleName(), _ -> type.getName()).equals(type.getName()) ? type.getSimpleName() : type.getName();
    }

    /** Those that a text needs: a type can be asked for, and not written in the end, or only in a comment. */
    String importsOf(String text)
    {
        var code = text.replaceAll("(?m)^ *//.*$", "");
        return this.known.entrySet().stream()
            .filter(one -> one.getValue().contains(".") && Pattern.compile("(?<![\\w.])" + one.getKey() + "\\b").matcher(code).find())
            .map(one -> "import " + one.getValue() + ";\n")
            .sorted()
            .collect(Collectors.joining())
        ;
    }

    /**
     * @param text as the code has it, such as {@code Collection<String>}
     * @param of the {@code String} of this one
     */
    record Written(Class<?> raw, String text, List<Written> of)
    {
        Written(Class<?> raw, String text)
        {
            this(raw, text, List.of());
        }
    }
}
