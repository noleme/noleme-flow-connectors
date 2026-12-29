package com.noleme.flow.connect.module.internal.code;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.lang.model.SourceVersion;

/**
 * The names that are taken in a part of the code.
 */
final class Names
{
    private final Set<String> taken;

    /** What every object has: a component or a method can't be named so. */
    static final List<String> OF_OBJECTS = List.of("clone", "equals", "finalize", "getClass", "hashCode", "notify", "notifyAll", "toString", "wait");

    Names(Collection<String> taken)
    {
        this.taken = new HashSet<>(taken);
    }

    /**
     * A name that nothing else has.
     *
     * @param name as a flow has it: {@code can-be-right} is {@code canBeRight}
     * @param otherwise what is added to it if it's taken
     */
    String of(String name, String otherwise)
    {
        var word = camel(name);
        return Stream.concat(Stream.of(word, word + otherwise), IntStream.iterate(2, i -> i + 1).mapToObj(i -> word + i))
            .filter(one -> !SourceVersion.isKeyword(one) && this.taken.add(one))
            .findFirst()
            .orElseThrow()
        ;
    }

    /** {@code orders-of-the-day} is {@code OrdersOfTheDay}. */
    static String ofClass(String name)
    {
        var word = camel(name);
        var type = Character.toUpperCase(word.charAt(0)) + word.substring(1);
        return isInLang(type) || type.equals(JavaTypes.RESULTS) ? type + "Flow" : type;
    }

    private static String camel(String name)
    {
        var words = Arrays.stream(name.split("[^\\p{L}\\p{N}]+")).filter(word -> !word.isEmpty()).toList();
        if (words.isEmpty())
            return "flow";
        var first = Character.toLowerCase(words.getFirst().charAt(0)) + words.getFirst().substring(1);
        var all = first + words.stream().skip(1).map(word -> Character.toUpperCase(word.charAt(0)) + word.substring(1)).collect(Collectors.joining());
        return Character.isJavaIdentifierStart(all.charAt(0)) ? all : "the" + all;
    }

    /** One such as {@code String} would hide the one that everything uses. */
    private static boolean isInLang(String type)
    {
        try {
            Class.forName("java.lang." + type);
            return true;
        }
        catch (ClassNotFoundException | LinkageError _) {
            return false;
        }
    }
}
