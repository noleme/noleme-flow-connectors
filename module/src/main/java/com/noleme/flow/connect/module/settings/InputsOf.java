package com.noleme.flow.connect.module.settings;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * For a {@code Map<String, Object>} of the constructor of a step: the inputs that another of its settings names, by key. The text of that
 * setting keeps its {@code ${key}}, as it is written, and the step tells what becomes of them. A query needs that: a value that is put in
 * its text can change what it does.
 * <p>
 * No one writes this parameter in a file. The class has the same constructor without it too, for a text that names no input.
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface InputsOf
{
    /** The name of the other setting, which is a text. */
    String value();
}
