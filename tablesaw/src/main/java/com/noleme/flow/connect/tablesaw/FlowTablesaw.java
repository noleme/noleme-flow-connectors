package com.noleme.flow.connect.tablesaw;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.transformer.Transformer;
import tech.tablesaw.api.ColumnType;
import tech.tablesaw.api.Row;
import tech.tablesaw.api.Table;
import tech.tablesaw.io.Source;
import tech.tablesaw.io.csv.CsvReadOptions;
import tech.tablesaw.io.csv.CsvWriteOptions;

import java.io.ByteArrayOutputStream;
import java.io.FilterReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Tablesaw's tables. What is done to one is written with Tablesaw itself, in a step.
 * <p>
 * Some of its methods change the table that they are called on ({@code addColumns}, {@code replaceColumn},
 * {@code setMissingTo}…). If several steps get the same table, one that calls them comes after a {@code pipe(Table::copy)}.
 */
public final class FlowTablesaw
{
    /* Tablesaw wants a character that starts a comment: a text never has this one at the start of a line */
    private static final char NO_COMMENT = '\uDFFF';
    /* The T may be a space */
    private static final DateTimeFormatter DATE_TIME = new DateTimeFormatterBuilder()
        .append(DateTimeFormatter.ISO_LOCAL_DATE)
        .appendPattern("['T'][' ']")
        .append(DateTimeFormatter.ISO_LOCAL_TIME)
        .toFormatter()
    ;

    private FlowTablesaw() {}

    /**
     * Reads a CSV with a header, in UTF-8. Every column holds strings.
     */
    public static Transformer<InputStream, Table> readCsv()
    {
        return readCsv(Map.of());
    }

    /**
     * Reads a CSV with a header, in UTF-8. One that doesn't have these columns fails, and so does a row that has more or fewer
     * values than the header.
     * <p>
     * Dates are in ISO 8601, unless the format tells otherwise: {@code csv -> csv.dateFormat(ofPattern("dd/MM/yyyy"))}.
     * <p>
     * Tablesaw leaves the commas of a number out: {@code 1,5} is 15. Read such a column as strings, then convert it.
     *
     * @param types the types of the columns that don't hold strings, by name. {@code SKIP} leaves a column out
     */
    public static Transformer<InputStream, Table> readCsv(Map<String, ColumnType> types)
    {
        return readCsv(types, _ -> {});
    }

    /**
     * Same as {@link #readCsv(Map)}, for a CSV of another kind.
     *
     * @param format what else to tell Tablesaw, e.g. {@code csv -> csv.separator(';')}
     */
    public static Transformer<InputStream, Table> readCsv(Map<String, ColumnType> types, Consumer<CsvReadOptions.Builder> format)
    {
        return in -> {
            var text = new Text(in, StandardCharsets.UTF_8);
            var csv = options(text).columnTypes(name -> types.getOrDefault(name, ColumnType.STRING));
            format.accept(csv);
            var options = csv.build();
            /* Tablesaw would ignore the types */
            if (!options.header())
                throw new IllegalArgumentException("a CSV without a header has no names to give types to: describe it with TableProperties");
            var table = read(options, text);
            var missing = types.keySet().stream()
                .filter(name -> types.get(name) != ColumnType.SKIP && !table.columnNames().contains(name))
                .toList()
            ;
            if (!missing.isEmpty())
                throw new IllegalArgumentException("missing columns " + missing + " in " + table.columnNames());
            return table;
        };
    }

    /**
     * Reads a CSV as it is described: in the table, columns have the names and the types of the description, and those that it
     * doesn't have are left out. A CSV that doesn't have one of the columns fails, and so does a row that has more or fewer values
     * than the others.
     */
    public static Transformer<InputStream, Table> readCsv(TableProperties properties)
    {
        return readCsv(properties, _ -> {});
    }

    /**
     * Same as {@link #readCsv(TableProperties)}, for what a description doesn't have.
     *
     * @param format what else to tell Tablesaw, e.g. {@code csv -> csv.dateFormat(ofPattern("dd/MM/yyyy"))}
     */
    public static Transformer<InputStream, Table> readCsv(TableProperties properties, Consumer<CsvReadOptions.Builder> format)
    {
        return in -> {
            var text = new Text(in, properties.charset().orElse(StandardCharsets.UTF_8));
            var columns = new DescribedColumns(properties);
            var csv = options(text);
            columns.describe(csv);
            format.accept(csv);
            var options = csv.build();
            /* Tablesaw would ignore the types */
            if (options.header() != properties.hasHeader().orElse(true))
                throw new IllegalArgumentException("the description says whether the CSV has a header: use withoutHeader()");
            return columns.name(read(options, text));
        };
    }

    private static CsvReadOptions.Builder options(Text text)
    {
        return CsvReadOptions.builder(text)
            /* By default, NA and null are missing values, and a line that starts with # is left out */
            .missingValueIndicator("")
            .commentPrefix(NO_COMMENT)
            /* By default, 03/04/2026 is the 4th of March */
            .dateFormat(DateTimeFormatter.ISO_LOCAL_DATE)
            .dateTimeFormat(DATE_TIME)
        ;
    }

    private static Table read(CsvReadOptions options, Text text) throws IOException
    {
        try {
            return Table.read().usingOptions(options);
        }
        finally {
            text.requireWhole();
        }
    }

    /**
     * Writes a table as a CSV with a header, in UTF-8.
     */
    public static Transformer<Table, byte[]> writeCsv()
    {
        return table -> {
            var csv = new ByteArrayOutputStream();
            /* Tablesaw can't write one that has none, such as what comes of no file at all */
            if (table.columnCount() == 0)
                return csv.toByteArray();
            table.write().usingOptions(CsvWriteOptions.builder(new OutputStreamWriter(csv, StandardCharsets.UTF_8))
                .ignoreLeadingWhitespaces(false)
                .ignoreTrailingWhitespaces(false)
                .build()
            );
            return csv.toByteArray();
        };
    }

    /**
     * Streams the rows of a table.
     *
     * @param row what to make of a row. It can't be the row itself, which moves on to the next one
     */
    public static <O> Transformer<Table, Generator<O>> rows(Transformer<Row, O> row)
    {
        return table -> {
            var rows = table.iterator();
            return () -> rows.hasNext() ? Next.item(row.transform(rows.next())) : Next.end();
        };
    }

    /**
     * Makes a map of a row, with its values by the names of their columns, in their order: {@code rows(FlowTablesaw::asMap)}. A
     * value that is missing is null.
     */
    public static Map<String, Object> asMap(Row row)
    {
        var values = new LinkedHashMap<String, Object>();
        for (var column : row.columnNames())
            values.put(column, row.isMissing(column) ? null : row.getObject(column));
        return values;
    }

    /**
     * A strict decoder: a text in another charset fails, instead of giving replacement characters. It isn't given as a
     * reader, since Tablesaw then leaves the thread that reads it running when it fails.
     * <p>
     * It keeps the failure of a read: the parser of Tablesaw 0.44.4 reads on another thread, which may tell that the text ends
     * before it tells why, and the table would hold a part of the rows.
     */
    private static final class Text extends Source
    {
        private volatile IOException failure;
        private volatile boolean isClosed = false;

        private Text(InputStream in, Charset charset)
        {
            super(in, charset);
        }

        @Override
        public Reader createReader(byte[] cached)
        {
            return new FilterReader(new InputStreamReader(this.inputStream(), this.getCharset().newDecoder())) {
                @Override
                public int read(char[] buffer, int offset, int length) throws IOException
                {
                    try {
                        return super.read(buffer, offset, length);
                    }
                    catch (IOException e) {
                        Text.this.failed(e);
                        throw e;
                    }
                    catch (RuntimeException | Error e) {
                        Text.this.failed(new IOException("failed to read a CSV", e));
                        throw e;
                    }
                }

                @Override
                public void close() throws IOException
                {
                    Text.this.isClosed = true;
                    super.close();
                }
            };
        }

        private void failed(IOException e)
        {
            /* Once a value is refused, the parser closes what it still reads */
            if (!this.isClosed)
                this.failure = e;
        }

        private void requireWhole() throws IOException
        {
            if (this.failure != null)
                throw this.failure;
            /* The parser takes an interruption for the end of the text too */
            if (Thread.currentThread().isInterrupted())
                throw new InterruptedIOException("interrupted while reading a CSV");
        }
    }
}
