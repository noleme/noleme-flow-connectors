package com.noleme.flow.connect.dflib.slice;

import com.noleme.flow.FlowOut;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.commons.slice.Contents;
import com.noleme.flow.slice.Slice;
import org.dflib.DataFrame;

import java.io.InputStream;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.dflib.Exp.$val;

/**
 * Reads each content as a table, and puts them together, in their order. A column tells which one a row comes from. If two
 * don't have the same columns, it fails: DFLib only keeps those that they all have. Without any content, the table has no
 * columns either.
 */
public final class OneDataFrame extends Slice<Contents, FlowOut<DataFrame>>
{
    private final Transformer<InputStream, DataFrame> read;
    private final String nameColumn;

    private record Named(String name, DataFrame table) {}

    /**
     * @param read e.g. {@code FlowDataFrame.readCsv()}
     * @param nameColumn the column that holds the name of the content, which none of them may have already
     */
    public OneDataFrame(Transformer<InputStream, DataFrame> read, String nameColumn)
    {
        super("one data frame");
        this.read = read;
        this.nameColumn = nameColumn;
    }

    @Override
    protected FlowOut<DataFrame> define(Contents contents)
    {
        return contents.content()
            .pipe(this.read)
            .join(contents.name(), (table, name) -> this.named(name, table))
            .accumulate(OneDataFrame::union)
        ;
    }

    private Named named(String name, DataFrame table)
    {
        /* DFLib would replace it */
        if (table.getColumnsIndex().contains(this.nameColumn))
            throw new IllegalArgumentException(name + " has a column " + this.nameColumn + " of its own");
        return new Named(name, table.cols(this.nameColumn).merge($val(name)));
    }

    private static DataFrame union(Collection<Named> tables)
    {
        if (tables.isEmpty())
            return DataFrame.empty();

        var first = tables.iterator().next();
        for (var table : tables)
        {
            if (!columns(table).equals(columns(first)))
                throw new IllegalArgumentException(table.name() + " has columns " + columns(table) + ", and " + first.name() + " has " + columns(first));
        }
        return DataFrame.union(tables.stream().map(Named::table).toList()).materialize();
    }

    private static Set<String> columns(Named table)
    {
        return new TreeSet<>(List.of(table.table().getColumnsIndex().toArray()));
    }
}
