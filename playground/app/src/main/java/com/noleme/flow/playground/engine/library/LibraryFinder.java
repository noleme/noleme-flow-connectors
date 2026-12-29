package com.noleme.flow.playground.engine.library;

import java.io.IOException;
import java.lang.StackWalker.Option;
import java.lang.StackWalker.StackFrame;
import java.net.URL;
import java.util.Enumeration;
import java.util.function.Supplier;

/**
 * What a thread that runs the code of modules has as its class loader. Many libraries look for their own parts through it, and those of a custom
 * module are only in its own: this one asks that of whoever is asking, which the calls in progress tell. Eclipse does the same for its plug-ins.
 * <p>
 * shortcut: Java keeps the class that {@code Class.forName} found with a class loader. In one run, two custom modules that look for the same class
 * with it get the one of the first. To be done by step, once noleme-flow tells which one a thread is about to run.
 */
public final class LibraryFinder extends ClassLoader
{
    private static final StackWalker CALLS = StackWalker.getInstance(Option.RETAIN_CLASS_REFERENCE);

    private LibraryFinder(ClassLoader playground)
    {
        super(playground);
    }

    /** Runs what may call a module. The threads that it starts have the same one, and the next call has another. */
    public static <T> T call(Supplier<T> code)
    {
        var thread = Thread.currentThread();
        var former = thread.getContextClassLoader();
        thread.setContextClassLoader(new LibraryFinder(former));
        try {
            return code.get();
        }
        finally {
            thread.setContextClassLoader(former);
        }
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException
    {
        return this.asking().loadClass(name);
    }

    @Override
    public URL getResource(String name)
    {
        return this.asking().getResource(name);
    }

    @Override
    public Enumeration<URL> getResources(String name) throws IOException
    {
        return this.asking().getResources(name);
    }

    /** The library of the latest call that is of one, or else the playground. */
    private ClassLoader asking()
    {
        return CALLS.walk(calls -> calls
            .map(StackFrame::getDeclaringClass)
            .map(Class::getClassLoader)
            .filter(Library.class::isInstance)
            .findFirst()
        ).orElse(this.getParent());
    }
}
