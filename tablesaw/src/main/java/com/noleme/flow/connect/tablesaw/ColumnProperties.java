package com.noleme.flow.connect.tablesaw;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import tech.tablesaw.api.ColumnType;

import java.util.Objects;
import java.util.Optional;

/**
 * A column of a CSV: what it holds, and where it is.
 *
 * @param type {@code SKIP} leaves it out, as does not describing it
 * @param name its name in the table. By default, the one that the file gives it
 * @param index its place in the file, from 0
 * @param header its name in the file, if it isn't the one of the table
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record ColumnProperties(ColumnType type, Optional<String> name, Optional<Integer> index, Optional<String> header)
{
    public ColumnProperties
    {
        Objects.requireNonNull(type, "type cannot be null");
        if (index.isPresent() && header.isPresent())
            throw new IllegalArgumentException("a column has either an index or a header: " + header.get());
        if (index.isEmpty() && header.isEmpty() && name.isEmpty())
            throw new IllegalArgumentException("a column needs a name, a header or an index");
    }

    /**
     * A column whose header is its name, unless {@link #from} tells otherwise.
     */
    public static ColumnProperties column(String name, ColumnType type)
    {
        return new ColumnProperties(type, Optional.of(name), Optional.empty(), Optional.empty());
    }

    public ColumnProperties from(String header)
    {
        return new ColumnProperties(this.type, this.name, Optional.empty(), Optional.of(header));
    }

    public ColumnProperties from(int index)
    {
        return new ColumnProperties(this.type, this.name, Optional.of(index), Optional.empty());
    }

    boolean isAt(int index, String header)
    {
        return this.index.map(own -> own == index).orElseGet(() -> this.header.or(this::name).equals(Optional.of(header)));
    }

    /**
     * Where it is in the file, as errors tell it.
     */
    String place()
    {
        return this.index.map(at -> "index " + at).or(() -> this.header).or(this::name).orElseThrow();
    }
}
