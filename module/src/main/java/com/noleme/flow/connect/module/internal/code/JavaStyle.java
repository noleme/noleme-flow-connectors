package com.noleme.flow.connect.module.internal.code;

/**
 * How the Java of a flow is laid out.
 *
 * @param width how many characters a line of a comment has
 * @param mostUnnamed how many arguments can be on one line. Beyond that, what each of them is can't be told at a glance: they have their names
 */
record JavaStyle(int width, int mostUnnamed)
{
    static final JavaStyle DEFAULT = new JavaStyle(120, 3);
}
