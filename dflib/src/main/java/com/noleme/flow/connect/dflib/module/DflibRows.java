package com.noleme.flow.connect.dflib.module;

import com.noleme.flow.connect.dflib.step.DflibListRows;
import com.noleme.flow.connect.module.item.Rows;
import com.noleme.flow.connect.module.item.RowsReader;
import org.dflib.DataFrame;

import java.util.List;
import java.util.Optional;

/** The rows of DFLib's tables. */
public final class DflibRows implements RowsReader
{
    @Override
    public Optional<Rows> read(Object value)
    {
        return value instanceof DataFrame table
            ? Optional.of(new Rows(table.height(), most -> List.copyOf(new DflibListRows().transform(table.head(most)))))
            : Optional.empty()
        ;
    }
}
