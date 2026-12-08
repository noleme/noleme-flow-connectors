package com.noleme.flow.connect.commons;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.transformer.Transformer;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * JSON, whatever the bytes come from.
 * <p>
 * Each step takes either a type, or one of Jackson's readers or writers, for anything else than the default: a mapper of your
 * own, a generic type, or another format, such as CSV or YAML.
 * <p>
 * By default, names are the ones of the Java type, those that it doesn't have are ignored, and dates are in ISO 8601.
 */
public final class FlowJson
{
    private static final JsonMapper MAPPER = JsonMapper.builder()
        .addModules(new JavaTimeModule(), new Jdk8Module())
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
        /* Several values where one is expected: the others would be ignored */
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .build()
    ;

    private FlowJson() {}

    /**
     * Reads a stream as a single value.
     *
     * @param type e.g. {@code Order.class}, {@code Order[].class}, or {@code JsonNode.class}
     */
    public static <O> Transformer<InputStream, O> parse(Class<O> type)
    {
        return parse(MAPPER.readerFor(type));
    }

    public static <O> Transformer<InputStream, O> parse(ObjectReader reader)
    {
        return reader::readValue;
    }

    /**
     * Same as {@link #parse(Class)}, for bytes: a message, or the content of a small file.
     */
    public static <O> Transformer<byte[], O> parseBytes(Class<O> type)
    {
        return parseBytes(MAPPER.readerFor(type));
    }

    public static <O> Transformer<byte[], O> parseBytes(ObjectReader reader)
    {
        return reader::readValue;
    }

    /**
     * Streams the values of an array, or of a text with one value per line, without reading them all at once.
     */
    public static <O> Transformer<InputStream, Generator<O>> values(Class<O> type)
    {
        return values(MAPPER.readerFor(type));
    }

    public static <O> Transformer<InputStream, Generator<O>> values(ObjectReader reader)
    {
        return in -> {
            var parser = reader.createParser(in);
            /* The iterator goes through an array from within */
            parser.nextToken();
            if (parser.isExpectedStartArrayToken())
                parser.clearCurrentToken();
            var values = reader.<O>readValues(parser);

            return () -> {
                if (values.hasNextValue())
                    return Next.item(values.nextValue());
                /* A second array, for one: the iterator ends with the first */
                if (parser.nextToken() != null)
                    throw MismatchedInputException.from(parser, reader.getValueType(), "there is something after the end of the array");
                return Next.end();
            };
        };
    }

    /**
     * Reads the values of an array, or of a text with one value per line, as a list: {@link #values(Class)} for what fits in
     * memory, such as the chunks of {@link FlowText#chunks()}.
     */
    public static <O> Transformer<InputStream, List<O>> parseAll(Class<O> type)
    {
        return parseAll(MAPPER.readerFor(type));
    }

    public static <O> Transformer<InputStream, List<O>> parseAll(ObjectReader reader)
    {
        Transformer<InputStream, Generator<O>> values = values(reader);
        return in -> {
            var generator = values.transform(in);
            var all = new ArrayList<O>();
            while (generator.next() instanceof Next.Item<O>(var value, _))
                all.add(value);
            return all;
        };
    }

    public static <I> Transformer<I, byte[]> write()
    {
        return write(MAPPER.writer());
    }

    public static <I> Transformer<I, byte[]> write(ObjectWriter writer)
    {
        return writer::writeValueAsBytes;
    }
}
