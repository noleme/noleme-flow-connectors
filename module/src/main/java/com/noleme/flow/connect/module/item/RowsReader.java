package com.noleme.flow.connect.module.item;

import com.noleme.flow.connect.module.FlowModule;

import java.util.Optional;

/**
 * Reads the tables of a library, for the steps that take anything, and for who shows what a run gave. It is declared as a service of
 * Java, as a {@link FlowModule} is, next to the library's own classes: {@link Items} finds it.
 */
@FunctionalInterface
public interface RowsReader
{
    /** Empty if it isn't one of its tables. */
    Optional<Rows> read(Object value);
}
