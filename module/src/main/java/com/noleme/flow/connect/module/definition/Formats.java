package com.noleme.flow.connect.module.definition;

import com.noleme.flow.connect.module.internal.settings.Settings;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.MapperBuilder;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.yaml.YAMLFactory;
import tools.jackson.dataformat.yaml.YAMLMapper;
import tools.jackson.dataformat.yaml.YAMLReadFeature;
import tools.jackson.dataformat.yaml.YAMLWriteFeature;

/** Read and write a {@link FlowDefinition}, and the settings in it. For YAML, see {@link FlowDefinition#ofYaml}. */
public final class Formats
{
    public static final ObjectMapper JSON = configured(JsonMapper.builder(JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build()));
    static final ObjectMapper YAML = configured(YAMLMapper.builder(YAMLFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
        .enable(YAMLReadFeature.EMPTY_STRING_AS_NULL)
        .disable(YAMLWriteFeature.WRITE_DOC_START_MARKER)
        .enable(YAMLWriteFeature.MINIMIZE_QUOTES, YAMLWriteFeature.ALWAYS_QUOTE_NUMBERS_AS_STRINGS)
    );

    private Formats() {}

    /**
     * Reads settings as those of a step or of a connection: with the defaults and the limits that the annotations of the record tell.
     *
     * @param settings may be null
     * @throws InvalidFlow with all that is wrong with them
     */
    public static <C extends Record> C settings(Class<C> type, ObjectNode settings)
    {
        return switch (Settings.read(type, settings)) {
            case Settings.Read<C>(var read) -> read;
            case Settings.Refused<C>(var problems) -> throw new InvalidFlow(problems);
        };
    }

    private static ObjectMapper configured(MapperBuilder<?, ?> mapper)
    {
        return mapper
            .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build()
        ;
    }
}
