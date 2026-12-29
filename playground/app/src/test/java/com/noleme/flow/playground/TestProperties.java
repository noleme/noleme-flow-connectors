package com.noleme.flow.playground;

import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;
import io.smallrye.config.source.yaml.YamlConfigSource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;

/** The properties of the application, for the tests that don't start it. */
public final class TestProperties
{
    private TestProperties() {}

    public static <T> T of(Class<T> type)
    {
        return of(type, Map.of());
    }

    /** @param changed by their whole name */
    public static <T> T of(Class<T> type, Map<String, String> changed)
    {
        try {
            return new SmallRyeConfigBuilder()
                .withSources(new YamlConfigSource(TestProperties.class.getResource("/application.yaml"), 100), new PropertiesConfigSource(changed, "changed", 200))
                .withMapping(type)
                .withValidateUnknown(false)
                .addDefaultInterceptors()
                .addDiscoveredConverters()
                .build()
                .getConfigMapping(type)
            ;
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
