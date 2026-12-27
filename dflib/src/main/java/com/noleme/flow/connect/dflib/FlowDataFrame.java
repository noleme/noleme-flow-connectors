package com.noleme.flow.connect.dflib;

import com.noleme.flow.actor.accumulator.Accumulator;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.interruption.InterruptionException;
import org.apache.commons.csv.CSVFormat;
import org.dflib.DataFrame;
import org.dflib.Exp;
import org.dflib.Hasher;
import org.dflib.JoinType;
import org.dflib.csv.Csv;
import org.dflib.csv.CsvLoader;
import org.dflib.row.RowProxy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * DFLib's tables. What is done to one is written with DFLib itself, in a step that ends with {@code materialize()}: most
 * columns are computed when they are read, which can fail if two branches of a flow do it at the same time.
 */
public final class FlowDataFrame
{
    private FlowDataFrame() {}

    /**
     * Reads a CSV with a header, in UTF-8. Every column holds strings.
     */
    public static Transformer<InputStream, DataFrame> readCsv()
    {
        return readCsv(Csv.loader());
    }

    /**
     * Reads a CSV in UTF-8, separated by commas. A row that isn't as wide as the first one fails.
     *
     * @param csv tells the types of the columns, e.g. {@code Csv.loader().longCol("amount")}
     */
    public static Transformer<InputStream, DataFrame> readCsv(CsvLoader csv)
    {
        return readCsv(csv, ',');
    }

    /**
     * Reads a CSV in UTF-8. A row that isn't as wide as the first one fails.
     *
     * @param csv tells the types of the columns, e.g. {@code Csv.loader().longCol("amount")}
     * @param separator what is between two values, set on the loader too
     */
    public static Transformer<InputStream, DataFrame> readCsv(CsvLoader csv, char separator)
    {
        /* This way of giving a format keeps what else the loader was told, such as emptyStringIsNull(). DFLib warns without the last two */
        csv.format(CSVFormat.DEFAULT.builder()
            .setDelimiter(separator)
            .setAllowMissingColumnNames(true)
            .setLenientEof(true)
            .build()
        );

        return in -> {
            try {
                return csv.load(new CsvText(in, separator)).materialize();
            }
            catch (RuntimeException e) {
                throw e.getCause() instanceof IOException cause ? cause : e;
            }
        };
    }

    /**
     * Writes a table as a CSV with a header, in UTF-8.
     */
    public static Transformer<DataFrame, byte[]> writeCsv()
    {
        return table -> Csv.saver().saveToString(table).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Streams the rows of a table.
     *
     * @param row what to make of a row; it mustn't return the row itself, which moves on to the next one
     */
    public static <O> Transformer<DataFrame, Generator<O>> rows(Transformer<RowProxy, O> row)
    {
        return table -> {
            var rows = table.iterator();
            return () -> rows.hasNext() ? Next.item(row.transform(rows.next())) : Next.end();
        };
    }

    /**
     * Makes a map of a row, with its values by the names of their columns, in their order: {@code rows(FlowDataFrame::asMap)}.
     */
    public static Map<String, Object> asMap(RowProxy row)
    {
        var values = new LinkedHashMap<String, Object>();
        for (var column : row.getIndex())
            values.put(column, row.get(column));
        return values;
    }

    /**
     * Makes a table of maps, with a column for each name that any of them has. It is empty for those that don't have it.
     */
    public static Transformer<Collection<? extends Map<String, ?>>, DataFrame> ofMaps()
    {
        return rows -> {
            var columns = new LinkedHashSet<String>();
            rows.forEach(row -> columns.addAll(row.keySet()));
            return rows.isEmpty() ? DataFrame.empty() : DataFrame.byMapRow().columnNames(columns.toArray(String[]::new)).of(List.<Map<String, ?>>copyOf(rows));
        };
    }

    /**
     * Puts the tables of a stream in one, one under the other. A column that some don't have is empty for them. Without any table, it
     * interrupts what follows: there would be no column for it to use.
     */
    public static Accumulator<DataFrame, DataFrame> concat()
    {
        return tables -> {
            if (tables.isEmpty())
                throw InterruptionException.interrupt();
            return DataFrame.empty().vConcat(JoinType.full, tables.toArray(DataFrame[]::new)).materialize();
        };
    }

    /**
     * Joins two tables where columns that both have hold the same values. DFLib gives these columns twice: here they are there once,
     * with what the first table has, or the other one for the rows that only it has.
     */
    public static BiTransformer<DataFrame, DataFrame, DataFrame> join(JoinType type, String... on)
    {
        if (on.length == 0)
            throw new IllegalArgumentException("on which columns?");
        var hasher = Hasher.of(on[0]);
        for (int i = 1; i < on.length; i++)
            hasher = hasher.and(on[i]);
        var values = hasher;

        return (table, other) -> {
            var join = switch (type) {
                case inner -> table.innerJoin(other);
                case left -> table.leftJoin(other);
                case right -> table.rightJoin(other);
                case full -> table.fullJoin(other);
            };
            var joined = join.on(values).select();
            var names = joined.getColumnsIndex();
            var twice = new ArrayList<String>();
            for (var name : on)
            {
                var again = names.get(table.width() + other.getColumnsIndex().position(name));
                joined = joined.cols(name).merge(Exp.ifNull(Exp.$col(name), Exp.$col(again)));
                twice.add(again);
            }
            return joined.colsExcept(twice.toArray(String[]::new)).select().materialize();
        };
    }

    /**
     * Passes a table through if it has these columns, and fails otherwise: DFLib's {@code toRecords} gives nulls and zeros
     * for those that are missing.
     */
    public static Transformer<DataFrame, DataFrame> requireColumns(String... names)
    {
        return table -> {
            var columns = table.getColumnsIndex();
            var missing = Arrays.stream(names).filter(name -> !columns.contains(name)).toList();
            if (!missing.isEmpty())
                throw new IllegalArgumentException("missing columns " + missing + " in " + Arrays.toString(columns.toArray()));
            return table;
        };
    }
}
