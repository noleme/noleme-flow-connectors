package com.noleme.flow.connect.module.settings;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The least and the most that a setting takes, both included. A form can tell them, and a flow that is out of them has a problem.
 */
@Target({ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface Limits
{
    long min() default Long.MIN_VALUE;
    long max() default Long.MAX_VALUE;
}
