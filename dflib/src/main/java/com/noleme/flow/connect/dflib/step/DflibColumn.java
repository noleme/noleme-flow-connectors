package com.noleme.flow.connect.dflib.step;

import org.dflib.csv.CsvLoader;

/**
 * A column of a CSV that isn't text.
 */
public record DflibColumn(String name, Type type)
{
    public enum Type { INTEGER, NUMBER, DECIMAL, BOOLEAN, DATE, DATE_TIME }

    void in(CsvLoader csv)
    {
        switch (this.type) {
            case INTEGER -> csv.longCol(this.name);
            case NUMBER -> csv.doubleCol(this.name);
            case DECIMAL -> csv.decimalCol(this.name);
            case BOOLEAN -> csv.boolCol(this.name);
            case DATE -> csv.dateCol(this.name);
            case DATE_TIME -> csv.dateTimeCol(this.name);
        }
    }
}
