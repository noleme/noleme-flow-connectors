package com.noleme.flow.connect.dflib;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.transformer.Transformer;
import org.apache.commons.csv.CSVFormat;
import org.dflib.DataFrame;
import org.dflib.csv.Csv;
import org.dflib.csv.CsvLoader;
import org.dflib.row.RowProxy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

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
