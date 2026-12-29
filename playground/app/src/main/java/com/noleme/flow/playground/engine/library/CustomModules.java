package com.noleme.flow.playground.engine.library;

import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.graph.FlowTypes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The modules that someone adds without building the playground again, from a folder: a JAR for each, with the libraries that it needs inside.
 * <p>
 * Each has its own class loader, for two of them to need two versions of a library.
 */
public final class CustomModules
{
    private static final Logger logger = LoggerFactory.getLogger(CustomModules.class);

    private CustomModules() {}

    /**
     * Those of the folder too, sorted by name. One that can't be used is logged and left out, such as one that has the name of another: the
     * others don't depend on it.
     *
     * @param directory may not be there
     */
    public static List<FlowModule<?>> with(List<FlowModule<?>> known, Path directory) throws IOException
    {
        var all = new ArrayList<>(known);
        if (Files.isDirectory(directory))
            for (var jar : jarsOf(directory))
                for (var module : in(jar))
                    add(module, jar, all);
        return all.stream()
            .<FlowModule<?>>map(module -> module)
            .sorted(Comparator.comparing(module -> module.name().inFiles()))
            .toList();
    }

    private static void add(FlowModule<?> module, Path jar, List<FlowModule<?>> all)
    {
        all.add(module);
        try {
            /* It refuses a name that is taken, and settings that aren't data. All that the pages ask of a module is asked here */
            new FlowTypes(all).describe();
            logger.info("The module {} is loaded from {}", module.name().inFiles(), jar);
        }
        catch (RuntimeException | LinkageError e) {
            all.removeLast();
            logger.error("The module {} of {} can't be used, and is left out", module.getClass().getName(), jar, e);
        }
    }

    private static List<FlowModule<?>> in(Path jar) throws IOException
    {
        /* It stays open: a class is read when a step first needs it */
        var library = new Library(jar, Thread.currentThread().getContextClassLoader());
        var modules = FlowModule.in(library).stream()
            .<FlowModule<?>>filter(module -> module.getClass().getClassLoader() == library)
            .toList();
        if (modules.isEmpty())
            logger.warn("No module is found in {}: a JAR declares its own in META-INF/services/{}", jar, FlowModule.class.getName());
        return modules;
    }

    private static List<Path> jarsOf(Path directory) throws IOException
    {
        try (var files = Files.list(directory)) {
            return files.filter(file -> file.toString().endsWith(".jar")).sorted().toList();
        }
    }
}
