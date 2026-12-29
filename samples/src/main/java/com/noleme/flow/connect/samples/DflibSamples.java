package com.noleme.flow.connect.samples;

import com.noleme.flow.Flow;
import com.noleme.flow.connect.commons.FlowFile;
import com.noleme.flow.connect.commons.slice.FilesOpenAll;
import com.noleme.flow.connect.dflib.FlowDataFrame;
import com.noleme.flow.connect.dflib.slice.DflibOneDataFrame;
import com.noleme.flow.connect.dflib.step.DflibColumn;
import com.noleme.flow.connect.dflib.step.DflibFilterRows;
import com.noleme.flow.connect.dflib.step.DflibGroupRows;
import com.noleme.flow.connect.dflib.step.DflibReadCsv;
import com.noleme.flow.connect.dflib.step.DflibSortRows;
import com.noleme.flow.connect.jdbc.FlowJdbc;
import com.noleme.flow.io.output.Recipient;
import com.noleme.flow.node.Node;
import org.dflib.DataFrame;
import org.dflib.Extractor;
import org.dflib.JoinType;
import org.dflib.Printers;
import org.dflib.csv.Csv;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import javax.sql.DataSource;

import static org.dflib.Exp.$col;
import static org.dflib.Exp.$long;
import static org.dflib.Exp.$str;
import static org.dflib.Exp.rowNum;

final class DflibSamples
{
    private DflibSamples() {}

    /**
     * Totals per customer, from a CSV to a CSV.
     */
    static Recipient<Path> report(Path orders, Path totals)
    {
        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .pipe(FlowDataFrame.readCsv(Csv.loader().longCol("amount"))) // the other columns are strings
            .pipe(table -> table
                .group("customer")
                .agg($col("customer").first().as("customer"), $long("amount").sum().as("total"))
                .sort($col("total").desc())
                .materialize()
            )
            .pipe(FlowDataFrame.writeCsv())
            .join(Flow.from(() -> totals), FlowFile.write())
            .collect()
        ;
    }

    /**
     * All the CSVs of a directory as one table, in the order of the files.
     */
    static Recipient<DataFrame> directory(Path directory)
    {
        return Flow.from(() -> directory)
            .pipe(new FilesOpenAll("*.csv", 4))
            .pipe(new DflibOneDataFrame(FlowDataFrame.readCsv(Csv.loader().longCol("amount")), "shop")) // a column tells which file a row comes from
            .collect()
        ;
    }

    /**
     * The customers with large orders, with the steps that a flow file has.
     */
    static Recipient<DataFrame> largest(Path orders)
    {
        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .pipe(new DflibReadCsv(Optional.of(List.of(new DflibColumn("amount", DflibColumn.Type.INTEGER))), ','))
            .pipe(new DflibFilterRows("long(amount) >= 1000")) // where, in a file
            .pipe(new DflibGroupRows(List.of("customer"), "customer, sum(long(amount)) as total")) // aggregate
            .pipe(new DflibSortRows("long(total) desc"))
            .collect()
        ;
    }

    /**
     * Cleans a table: missing names, duplicates, case, renamed columns.
     */
    static Recipient<DataFrame> cleaned(Path orders)
    {
        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .pipe(FlowDataFrame.readCsv(Csv.loader().emptyStringIsNull().longCol("amount", 0)))
            .pipe(FlowDataFrame.requireColumns("id", "customer", "amount"))
            .pipe(table -> table
                .rows($col("customer").isNotNull()).select()
                .rows().unique("id").select()
                .cols("customer").merge($str("customer").mapVal(name -> name.strip().toLowerCase()))
                .cols("row").merge(rowNum())
                .cols("id", "customer", "amount").selectAs("order", "customer", "cents")
                .materialize()
            )
            .collect()
        ;
    }

    record Reports(DataFrame largest, DataFrame perCustomer) {}

    /**
     * Two reports from one table, computed at the same time.
     */
    static Recipient<Reports> branches(Path orders)
    {
        var table = Flow.from(() -> orders)
            .open(Files::newInputStream)
            .pipe(FlowDataFrame.readCsv(Csv.loader().longCol("amount"))) // materialized, so that both can read it at once
        ;
        var largest = table.pipe(all -> all.sort($col("amount").desc()).head(2).materialize());
        var perCustomer = table.pipe(all -> all.group("customer").agg($col("customer").first().as("customer"), $long("amount").sum().as("total")).materialize());

        return largest.join(perCustomer, Reports::new).collect();
    }

    /**
     * Joins two tables that are read at the same time.
     */
    static Recipient<DataFrame> joined(Path orders, Path customers)
    {
        var names = Flow.from(() -> customers)
            .open(Files::newInputStream)
            .pipe(FlowDataFrame.readCsv())
        ;
        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .pipe(FlowDataFrame.readCsv(Csv.loader().longCol("amount")))
            .join(names, (left, right) -> left
                .leftJoin(right).on("customer", "id")
                .cols("customer", "amount", "name")
                .select()
                .materialize()
            )
            .collect()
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
            .pipe(FlowDataFrame.readCsv(Csv.loader().longCol("amount")))
            .pipe(FlowDataFrame.requireColumns("customer", "amount"))
            .stream(FlowDataFrame.rows(row -> new Total(row.get("customer", String.class), row.getLong("amount")))).setMaxParallelism(4)
            .pipe(total -> total.customer() + " owes " + total.amount()) // or a request per row
            .accumulate()
            .collect()
        ;
    }

    /**
     * A table from the rows of a database.
     */
    static Recipient<DataFrame> fromDatabase(DataSource database)
    {
        return Flow.open(database::getConnection)
            .open(FlowJdbc.query("select * from orders order by id"))
            .stream(FlowJdbc.rows(JdbcSamples::order))
            .accumulate(orders -> DataFrame
                .byRow(Extractor.$col(Order::customer), Extractor.$long(Order::amount))
                .columnNames("customer", "amount")
                .ofIterable(orders)
            )
            .collect()
        ;
    }

    /**
     * A table of any query, whose columns are those of the query.
     */
    static Recipient<DataFrame> anyQuery(DataSource database, String sql)
    {
        return Flow.open(database::getConnection)
            .open(FlowJdbc.query(sql))
            .stream(FlowJdbc.rows(FlowJdbc::asMap))
            .accumulate(rows -> FlowDataFrame.ofMaps().transform(rows))
            .collect()
        ;
    }

    /**
     * Joins two tables on two columns, which are there once.
     */
    static Recipient<DataFrame> leftOver(Path sales, Path stock)
    {
        var left = Flow.from(() -> stock)
            .open(Files::newInputStream)
            .pipe(FlowDataFrame.readCsv(Csv.loader().longCol("left")))
        ;
        return Flow.from(() -> sales)
            .open(Files::newInputStream)
            .pipe(FlowDataFrame.readCsv(Csv.loader().longCol("sold")))
            .join(left, FlowDataFrame.join(JoinType.full, "shop", "product"))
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
            .pipe(FlowDataFrame.readCsv(Csv.loader().longCol("amount")))
            .sink(table -> System.out.println(Printers.tabular.print(table)))
        ;
    }
}
