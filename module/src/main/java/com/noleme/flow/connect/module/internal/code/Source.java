package com.noleme.flow.connect.module.internal.code;

import com.noleme.flow.connect.module.internal.code.JavaTypes.Written;

/**
 * What a step takes: a node, and the type of its values.
 *
 * @param isNonFatal whether the step does without a value of another type
 */
record Source(Chain chain, Written type, boolean isNonFatal) {}
