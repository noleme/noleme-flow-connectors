package com.noleme.flow.connect.module;

import java.util.regex.Pattern;

/**
 * What a module is known by, wherever it is used: the files that have its steps depend on it, so it never changes.
 *
 * @param namespace whose it is, as a domain written backwards, such as {@code com.acme}: two modules of different people can't have the
 *                  same name
 * @param localName such as {@code crm}
 */
public record ModuleName(String namespace, String localName)
{
    /** Of the modules of this library. */
    public static final String NOLEME = "com.noleme";

    private static final Pattern NAMESPACE = Pattern.compile("[a-z][a-z0-9-]*(\\.[a-z][a-z0-9-]*)+");
    private static final Pattern LOCAL_NAME = Pattern.compile("[a-z][a-z0-9-]*");

    public ModuleName
    {
        if (!NAMESPACE.matcher(namespace).matches())
            throw new IllegalArgumentException("a namespace is written as com.acme, and is given " + namespace);
        if (!LOCAL_NAME.matcher(localName).matches())
            throw new IllegalArgumentException("the name of a module is made of lowercase letters, digits and -, and is given " + localName);
    }

    public static ModuleName of(String namespace, String localName)
    {
        return new ModuleName(namespace, localName);
    }

    /** What comes before its types in a file: {@code com.acme.crm}, or {@code s3} alone for one of this library. */
    public String inFiles()
    {
        return this.namespace.equals(NOLEME) ? this.localName : this.namespace + "." + this.localName;
    }
}
