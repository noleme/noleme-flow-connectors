package com.noleme.flow.connect.module.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;

/** What the libraries of an application declare. */
public final class Services
{
    private static final Logger logger = LoggerFactory.getLogger(Services.class);

    private Services() {}

    /** Without those that can't be loaded, such as one that needs a library that isn't there: the others don't depend on them. */
    public static <S> List<S> all(ServiceLoader<S> declared)
    {
        var all = new ArrayList<S>();
        var each = declared.iterator();
        while (true)
        {
            try {
                if (!each.hasNext())
                    return List.copyOf(all);
                all.add(each.next());
            }
            catch (ServiceConfigurationError | LinkageError e) {
                logger.error("What a library declares can't be loaded, and is left out", e);
            }
        }
    }
}
