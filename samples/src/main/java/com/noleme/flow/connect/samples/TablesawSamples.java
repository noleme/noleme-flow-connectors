package com.noleme.flow.connect.samples;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.FlowFile;
import com.noleme.flow.connect.commons.FlowJson;
import com.noleme.flow.connect.commons.generator.BatchGenerator;
import com.noleme.flow.connect.commons.slice.FilesOpenAll;
import com.noleme.flow.connect.jdbc.FlowJdbc;
import com.noleme.flow.connect.tablesaw.FlowTablesaw;
import com.noleme.flow.connect.tablesaw.TableProperties;
import com.noleme.flow.connect.tablesaw.slice.TablesawOneTable;
import com.noleme.flow.io.output.Recipient;
import com.noleme.flow.node.Node;
import tech.tablesaw.api.BooleanColumn;
import tech.tablesaw.api.LongColumn;
import tech.tablesaw.api.StringColumn;
import tech.tablesaw.api.Table;
import tech.tablesaw.plotly.api.VerticalBarPlot;
import tech.tablesaw.plotly.components.Page;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Map;
import javax.sql.DataSource;

import static com.noleme.flow.connect.tablesaw.ColumnProperties.column;
import static java.time.format.DateTimeFormatter.ofPattern;
import static tech.tablesaw.aggregate.AggregateFunctions.sum;
import static tech.tablesaw.api.ColumnType.LOCAL_DATE;
import static tech.tablesaw.api.ColumnType.LONG;
import static tech.tablesaw.api.ColumnType.STRING;

final class TablesawSamples
{
    private TablesawSamples() {}

    static void main() throws RunException
    {
        var totals = report(Path.of("orders.csv"), Path.of("totals.csv"));
        Flow.createPipeline(totals).run();
    }

    /**
     * Totals per customer, from a CSV to a CSV.
     */
    static Recipient<Path> report(Path orders, Path totals)
    {
        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG))) // the other columns are strings
            .pipe(table -> table.summarize("amount", sum).by("customer"))
            .pipe(sums -> Table.create(
                sums.column("customer"),
                sums.doubleColumn("Sum [amount]").asLongColumn().setName("total") // Tablesaw's sums are doubles
            ))
            .pipe(sums -> sums.sortDescendingOn("total"))
            .pipe(FlowTablesaw.writeCsv())
            .join(Flow.from(() -> totals), FlowFile.write())
            .collect()
        ;
    }

    /**
     * Cleans a table: missing names, duplicates, case, a renamed column.
     */
    static Recipient<Table> cleaned(Path orders)
    {
        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG)))
            .pipe(table -> table.dropWhere(table.column("customer").isMissing()))
            .pipe(Table::dropDuplicateRows)
            .pipe(table -> table.replaceColumn(table.stringColumn("customer").map(String::toLowerCase)))
            .pipe(table -> table.replaceColumn(table.longColumn("amount").setMissingTo(0L).setName("cents")))
            .collect()
        ;
    }

    /**
     * All the CSVs of a directory as one table, in the order of the files.
     */
    static Recipient<Table> directory(Path directory)
    {
        return Flow.from(() -> directory)
            .pipe(new FilesOpenAll("*.csv", 4))
            .pipe(new TablesawOneTable(FlowTablesaw.readCsv(Map.of("amount", LONG)), "shop")) // a column tells which file a row comes from
            .collect()
        ;
    }

    /**
     * Prints a table.
     */
    static Node print(Path orders)
    {
        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG)))
            .sink(table -> System.out.println(table.print()))
        ;
    }

    record Total(String customer, long amount) {}

    /**
     * Handles a table row by row, e.g. for a request per row.
     */
    static Recipient<Collection<String>> rowByRow(Path orders)
    {
        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG)))
            .pipe(table -> table.dropWhere(table.column("amount").isMissing())) // getLong gives a huge negative number for these
            .stream(FlowTablesaw.rows(row -> new Total(row.getString("customer"), row.getLong("amount")))).setMaxParallelism(4)
            .pipe(total -> total.customer() + " owes " + total.amount()) // or a request per row
            .accumulate()
            .collect()
        ;
    }

    record Reports(Table flagged, Table perCustomer) {}

    /**
     * Two reports from one table, computed at the same time, one of which adds a column.
     */
    static Recipient<Reports> branches(Path orders)
    {
        var table = Flow.from(() -> orders)
            .open(Files::newInputStream)
            .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG)))
        ;
        var flagged = table
            .pipe(Table::copy) // addColumns changes the table that it's given, while the other branch reads it
            .pipe(all -> all.addColumns(BooleanColumn.create("large", all.longColumn("amount").isGreaterThan(1_000), all.rowCount())))
        ;
        var perCustomer = table.pipe(all -> all.summarize("amount", sum).by("customer"));

        return flagged.join(perCustomer, Reports::new).collect();
    }

    /**
     * Joins two tables that are read at the same time.
     */
    static Recipient<Table> joined(Path orders, Path customers)
    {
        var names = Flow.from(() -> customers)
            .open(Files::newInputStream)
            .pipe(FlowTablesaw.readCsv())
        ;
        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG)))
            .join(names, (left, right) -> left.joinOn("customer").leftOuter(right, "id"))
            .pipe(table -> table.sortOn("id")) // a join gives the rows in the order of its key
            .collect()
        ;
    }

    /**
     * A table straight from a query.
     */
    static Recipient<Table> fromDatabase(DataSource database)
    {
        return Flow.open(database::getConnection)
            .open(FlowJdbc.query("select customer, amount from orders order by id"))
            .pipe(rows -> Table.read().db(rows)) // the types are those of the query
            .collect()
        ;
    }

    private static final String SAVE = "insert into orders (id, customer, amount) values (?, ?, ?)";

    /**
     * A table into a database, in batches.
     */
    static Node toDatabase(Path orders, DataSource database)
    {
        var rows = FlowTablesaw.rows(row -> new Order(row.getString("id"), row.getString("customer"), row.getLong("amount"), null));

        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG)))
            .stream(table -> BatchGenerator.of(rows.transform(table), 500))
            .sink(FlowJdbc.writeAll(database, SAVE, (statement, order) -> {
                statement.setString(1, order.id());
                statement.setString(2, order.customer());
                statement.setLong(3, order.amount());
            }))
        ;
    }

    /**
     * A table from JSON records.
     */
    static Recipient<Table> fromRecords(Path orders)
    {
        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .stream(FlowJson.values(Order.class))
            .accumulate(all -> Table.create(
                StringColumn.create("customer", all.stream().map(Order::customer)),
                LongColumn.create("amount", all.stream().mapToLong(Order::amount))
            ))
            .collect()
        ;
    }

    /**
     * A CSV whose separator, charset and columns are described in a JSON file.
     */
    static Recipient<Table> described(Path orders, Path description)
    {
        var properties = Flow.from(() -> description)
            .open(Files::newInputStream)
            .pipe(FlowJson.parse(TableProperties.class))
        ;
        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .join(properties, (in, described) -> FlowTablesaw.readCsv(described).transform(in))
            .collect()
        ;
    }

    private static final TableProperties PAYMENTS = TableProperties.of(
        column("order", STRING).from(0),
        column("paid", LOCAL_DATE).from(2),
        column("amount", LONG).from(3)
    ).withoutHeader();

    /**
     * A CSV without a header, described in the code.
     */
    static Recipient<Table> withoutHeader(Path payments)
    {
        return Flow.from(() -> payments)
            .open(Files::newInputStream)
            .pipe(FlowTablesaw.readCsv(PAYMENTS, csv -> csv.separator(';').dateFormat(ofPattern("dd/MM/yyyy"))))
            .collect()
        ;
    }

    /**
     * A bar chart, as a page of HTML.
     */
    static Recipient<Path> chart(Path orders, Path page)
    {
        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG)))
            .pipe(table -> table.summarize("amount", sum).by("customer"))
            .pipe(sums -> VerticalBarPlot.create("Totals", sums, "customer", "Sum [amount]"))
            .pipe(figure -> Page.pageBuilder(figure, "chart").build().asJavascript()) // a page of HTML, despite its name
            .pipe(html -> html.getBytes(StandardCharsets.UTF_8))
            .join(Flow.from(() -> page), FlowFile.write())
            .collect()
        ;
    }
}
