package com.noleme.flow.connect.module.internal.step;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.internal.settings.Schemas;
import com.noleme.flow.connect.module.internal.settings.Setting;
import com.noleme.flow.connect.module.internal.settings.Settings;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.node.ObjectNode;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * A public class that is made from settings, for a step or what goes around it. They are what its constructor takes, apart from what its
 * module needs.
 */
public record MadeClass(Constructor<?> constructor, List<Setting> parameters)
{
    /**
     * @throws IllegalArgumentException if it can't be one, with what to do about it
     */
    public static MadeClass of(Class<?> type)
    {
        if (!Modifier.isPublic(type.getModifiers()))
            throw refused(type, "isn't public, and flows that are written in Java use it too");
        var constructor = constructorOf(type);
        return new MadeClass(constructor, isCanonical(constructor) ? Setting.of(type) : Arrays.stream(constructor.getParameters()).map(parameter -> named(type, parameter)).toList());
    }

    /** The one that says so, that of the components of a record, or the only one. */
    private static Constructor<?> constructorOf(Class<?> type)
    {
        var all = List.of(type.getConstructors());
        var told = all.stream().filter(one -> one.isAnnotationPresent(JsonCreator.class)).toList();
        var found = told.isEmpty() ? all.stream().filter(one -> !type.isRecord() || isCanonical(one)).toList() : told;
        if (found.size() != 1)
            throw refused(type, "has " + found.size() + " public constructors. It needs one for its settings, with @JsonCreator if there are others");
        return found.getFirst();
    }

    private static boolean isCanonical(Constructor<?> constructor)
    {
        var type = constructor.getDeclaringClass();
        return type.isRecord() && Arrays.equals(constructor.getParameterTypes(), Arrays.stream(type.getRecordComponents()).map(RecordComponent::getType).toArray());
    }

    private static Setting named(Class<?> type, Parameter parameter)
    {
        if (!parameter.isNamePresent())
            throw refused(type, "doesn't tell the names of its settings. Compile it with -parameters");
        return Setting.of(parameter);
    }

    static IllegalArgumentException refused(Class<?> type, String why)
    {
        return new IllegalArgumentException(type.getName() + " " + why);
    }

    /** @param needs what its module does */
    public boolean takes(Class<?> needs)
    {
        return this.parameters.stream().anyMatch(parameter -> parameter.type() == needs);
    }

    /**
     * @throws IllegalArgumentException if one isn't data, nor what its module needs
     */
    public ObjectNode schema(Class<?> needs)
    {
        return Schemas.of(this.constructor.getDeclaringClass().getSimpleName(), this.settings(needs));
    }

    /**
     * It is made once without what its module needs, for it to refuse what it does.
     *
     * @param config may be null
     */
    public Settings<Arguments> read(Class<?> needs, ObjectNode config)
    {
        return Settings.read(this.settings(needs), config, settings -> {
            var values = new ArrayList<Optional<Object>>();
            for (var parameter : this.parameters)
                values.add(parameter.type() == needs ? Optional.empty() : Optional.of(valueOf(parameter, settings)));
            var arguments = new Arguments(List.copyOf(values));
            this.make(null, arguments);
            return arguments;
        });
    }

    private List<Setting> settings(Class<?> needs)
    {
        return this.parameters.stream().filter(parameter -> parameter.type() != needs).flatMap(parameter -> parameter.unwrapped().stream()).toList();
    }

    private static Object valueOf(Setting setting, ObjectNode settings)
    {
        if (setting.isUnwrapped())
            return Formats.JSON.treeToValue(settings.deepCopy().retain(setting.unwrapped().stream().map(Setting::inFiles).toList()), Formats.JSON.constructType(setting.type()));
        if (!settings.hasNonNull(setting.inFiles()))
            return Optional.empty();
        try {
            return Formats.JSON.treeToValue(settings.get(setting.inFiles()), Formats.JSON.constructType(setting.type()));
        }
        catch (JacksonException e) {
            throw JacksonException.wrapWithPath(e, settings, setting.inFiles());
        }
    }

    /** @param resource what its module needs. It may be null, for a step that isn't run */
    public Object make(Object resource, Arguments arguments)
    {
        try {
            return this.constructor.newInstance(arguments.values().stream().map(value -> value.orElse(resource)).toArray());
        }
        catch (InvocationTargetException e) {
            throw e.getCause() instanceof RuntimeException refused ? refused : new IllegalStateException(e.getCause());
        }
        catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
