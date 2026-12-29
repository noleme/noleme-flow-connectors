package com.noleme.flow.connect.module.internal.code;

import com.noleme.flow.connect.module.internal.code.JavaTypes.Written;
import com.noleme.flow.connect.module.internal.core.FlowInput;
import com.noleme.flow.connect.module.internal.core.FlowInput.Many;
import com.noleme.flow.connect.module.internal.step.StepClass;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.connect.module.variable.VariableProvider;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

/**
 * Writes what a flow is given as what a setting takes, or what another flow is given. A file has texts and numbers, whose type only
 * matters to who reads them, where Java has to be told.
 */
final class Conversions
{
    private final JavaTypes types;

    /** What has the value of an input, which is of its type. */
    record Expression(String text, Written type) {}

    Conversions(JavaTypes types)
    {
        this.types = types;
    }

    /** The type of the values of an input. */
    Written typeOf(FlowInput input)
    {
        return switch (input) {
            case FlowInput.Line _, FlowInput.Text _, FlowInput.Choice _ -> JavaTypes.STRING;
            case FlowInput.Number _ -> this.types.of(BigDecimal.class);
            case FlowInput.Date _ -> this.types.of(LocalDate.class);
            case FlowInput.Flag _ -> this.types.of(Boolean.class);
            case FlowInput.Json _ -> JavaTypes.OBJECT;
            case Many many -> this.types.generic(Collection.class, List.of(isOfTexts(many) ? JavaTypes.STRING : JavaTypes.OBJECT));
        };
    }

    /** The type of the values of a variable. */
    Written typeOf(VariableProvider variable)
    {
        return this.types.of(variable.example().getClass());
    }

    /** The same, for what is written in a file. */
    static Type settingOf(FlowInput input)
    {
        return switch (input) {
            case FlowInput.Line _, FlowInput.Text _, FlowInput.Choice _ -> String.class;
            case FlowInput.Number _ -> BigDecimal.class;
            case FlowInput.Date _ -> LocalDate.class;
            case FlowInput.Flag _ -> Boolean.class;
            case FlowInput.Json _ -> Object.class;
            case Many many -> new ListOf(isOfTexts(many) ? String.class : Object.class);
        };
    }

    private static boolean isOfTexts(Many many)
    {
        return many.of() == Many.Of.TEXT;
    }

    private record ListOf(Type item) implements ParameterizedType
    {
        @Override
        public Type[] getActualTypeArguments()
        {
            return new Type[] {this.item};
        }

        @Override
        public Type getRawType()
        {
            return List.class;
        }

        @Override
        public Type getOwnerType()
        {
            return null;
        }
    }

    /**
     * @param type that of the setting which the input gives a value to
     * @throws IllegalArgumentException if there is no way from one to the other
     */
    String of(Expression input, Type type)
    {
        var wanted = StepClass.raw(type);
        var from = input.type().raw();
        if (from == String.class)
            return this.ofText(input.text(), wanted);
        if (from == Collection.class)
            return this.ofList(input, type);
        if (wanted == String.class || from == LocalDate.class && wanted == Object.class)
            return input.text() + (from == BigDecimal.class ? ".toPlainString()" : ".toString()");
        if (wanted.isAssignableFrom(from) || from == Boolean.class && wanted == boolean.class)
            return input.text();
        if (from != BigDecimal.class)
            throw refused(input, wanted);
        return input.text() + switch (wanted.getSimpleName()) {
            case "int", "Integer" -> ".intValueExact()";
            case "long", "Long" -> ".longValueExact()";
            case "double", "Double" -> ".doubleValue()";
            default -> throw refused(input, wanted);
        };
    }

    private String ofText(String text, Class<?> wanted)
    {
        if (wanted.isAssignableFrom(String.class))
            return text;
        if (wanted.isEnum())
            return this.types.name(wanted) + ".valueOf(" + text + ")";
        return switch (wanted.getSimpleName()) {
            case "int", "Integer" -> "Integer.parseInt(" + text + ")";
            case "long", "Long" -> "Long.parseLong(" + text + ")";
            case "double", "Double" -> "Double.parseDouble(" + text + ")";
            case "boolean", "Boolean" -> "Boolean.parseBoolean(" + text + ")";
            case "char", "Character" -> text + ".charAt(0)";
            default -> {
                if (wanted == BigDecimal.class)
                    yield "new " + this.types.name(wanted) + "(" + text + ")";
                if (wanted == LocalDate.class || wanted == Duration.class)
                    yield this.types.name(wanted) + ".parse(" + text + ")";
                if (wanted == URI.class)
                    yield this.types.name(wanted) + ".create(" + text + ")";
                if (wanted == Path.class)
                    yield this.types.name(wanted) + ".of(" + text + ")";
                throw refused(new Expression(text, JavaTypes.STRING), wanted);
            }
        };
    }

    private String ofList(Expression input, Type type)
    {
        var wanted = StepClass.raw(type);
        if (wanted == Object.class)
            return input.text();
        var item = type instanceof ParameterizedType list ? StepClass.raw(list.getActualTypeArguments()[0]) : Object.class;
        if (!wanted.isAssignableFrom(List.class) || !item.isAssignableFrom(String.class))
            throw refused(input, wanted);
        return item == Object.class || input.type().of().getFirst().raw() == String.class
            ? this.types.name(List.class) + ".copyOf(" + input.text() + ")"
            : input.text() + ".stream().map(String::valueOf).toList()"
        ;
    }

    private static IllegalArgumentException refused(Expression input, Class<?> wanted)
    {
        return new IllegalArgumentException("makes a " + wanted.getSimpleName() + " of " + input.text() + ", which can't be written in Java yet");
    }

    /** What an input of another flow takes, of one that this one has. */
    String ofValue(Expression given, FlowInput input)
    {
        if (input instanceof FlowInput.Json && given.type().raw() == String.class)
            return this.types.name(Items.class) + ".read(" + given.text() + ")";
        if (!(input instanceof Many many))
            return this.of(given, settingOf(input));
        return given.type().text().equals(this.typeOf(many).text())
            ? given.text()
            : this.types.name(Items.class) + (isOfTexts(many) ? ".asTexts(" : ".asList(") + given.text() + ")"
        ;
    }

    /** A node whose values are what an input of another flow takes: it reads them as what someone typed. */
    Chain ofNode(Source source, FlowInput input)
    {
        /* What is in a list may be read as something else */
        if (!(input instanceof Many || input instanceof FlowInput.Json) && source.type().text().equals(this.typeOf(input).text()))
            return source.chain();
        return source.chain().then(".pipe(" + switch (input) {
            case FlowInput.Line _, FlowInput.Text _, FlowInput.Choice _ -> "String::valueOf";
            case FlowInput.Number _ -> "value -> new " + this.types.name(BigDecimal.class) + "(String.valueOf(value))";
            case FlowInput.Date _ -> "value -> " + this.types.name(LocalDate.class) + ".parse(String.valueOf(value))";
            case FlowInput.Flag _ -> "value -> Boolean.valueOf(String.valueOf(value))";
            case FlowInput.Json _ -> "value -> " + this.types.name(Items.class) + ".plain(" + this.types.name(Items.class) + ".json(value))";
            case Many many -> {
                var reader = isOfTexts(many) ? "asTexts" : "asList";
                var items = this.types.name(Items.class);
                yield Collection.class.isAssignableFrom(source.type().raw())
                    ? items + "::" + reader
                    : "value -> " + items + "." + reader + "((" + this.types.name(Collection.class) + "<?>) value)"
                ;
            }
        } + ")");
    }
}
