package com.noleme.flow.playground.engine.library;

import com.noleme.flow.Concurrency;
import com.noleme.flow.Flow;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.graph.FlowTypes;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.ToolProvider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustomModulesTest
{
    @TempDir
    Path work;
    private Path directory;

    private static final List<FlowModule<?>> KNOWN = FlowModule.all();
    private static final String DECLARED = "META-INF/services/" + FlowModule.class.getName();

    @BeforeEach
    void directory() throws IOException
    {
        this.directory = Files.createDirectory(this.work.resolve("custom-modules"));
    }

    @Test
    void eachHasTheLibrariesItCameWith() throws Exception
    {
        /* The same class in both, which isn't the same */
        this.module("Bells", "bells", this.library("ding"), "bells");
        this.module("Lamps", "lamps", this.library("click"), "lamps");

        var modules = CustomModules.with(KNOWN, this.directory);
        assertEquals(KNOWN.size() + 2, modules.size());
        assertEquals("ding", said(modules, "com.acme.bells"));
        assertEquals("click", said(modules, "com.acme.lamps"));
    }

    @Test
    void oneThatCantBeUsedIsLeftOut() throws Exception
    {
        this.module("Bells", "bells", this.library("ding"), "a");
        this.module("Lamps", "bells", this.library("click"), "b, with a name that is taken");
        this.jar("c, without what it needs", List.of(this.compiled("Gates", source("Gates", "gates", "\"\"").replace("\"Says a word\"", "Words.WORD"), Optional.of(this.library("knock")))), Map.of(DECLARED, "com.acme.Gates"));
        this.jar("d, whose class isn't there", List.of(), Map.of(DECLARED, "com.acme.Nothing"));
        this.jar("e, without a module", List.of(this.library("hush")), Map.of());
        Files.writeString(this.directory.resolve("f, not a JAR.jar"), "nope");
        Files.writeString(this.directory.resolve("notes.txt"), "nope");

        var modules = CustomModules.with(KNOWN, this.directory);
        assertEquals("ding", said(modules, "com.acme.bells"));
        assertTrue(modules.containsAll(KNOWN));
        assertEquals(KNOWN.size() + 1, modules.size());
    }

    @Test
    void theFolderMayNotBeThere() throws IOException
    {
        assertEquals(KNOWN, CustomModules.with(KNOWN, this.work.resolve("nowhere")));
    }

    /** Many libraries look for their parts through the running thread: a client that a connection opens, for one. */
    @Test
    void eachFindsItsOwnThroughTheThread() throws Exception
    {
        this.module("Bells", "bells", this.library("ding"), "bells");
        this.module("Lamps", "lamps", this.library("click"), "lamps");

        var modules = CustomModules.with(KNOWN, this.directory);
        assertEquals("[ding, ding, ding, ding]", found(modules, "com.acme.bells").toString());
        assertEquals("[click, click, click, click]", found(modules, "com.acme.lamps").toString());
    }

    /** What its connection, a step, a stream and an accumulator found. */
    private static Object found(List<FlowModule<?>> modules, String module)
    {
        var flow = new FlowTypes(modules).check(FlowDefinition.ofYaml("""
            connections:
              client: { type: %1$s }
            steps:
              found:  { type: %1$s.found }
              all:    { type: %1$s.in-a-slice, in: found }
              result: { type: flow.collect, in: all, config: { name: words } }
            """.formatted(module))).forRun(Map.of());
        return LibraryFinder.call(() -> {
            try (var connections = flow.connect(_ -> Optional.empty())) {
                return Flow.createParallel(Concurrency.of(4), flow.build(connections.and())).run(flow.input()).get("words");
            }
            catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    /** What a step that needs nothing gives. */
    private static Object said(List<FlowModule<?>> modules, String module) throws Exception
    {
        var flow = new FlowTypes(modules).check(FlowDefinition.ofYaml("""
            steps:
              word:   { type: %s.word }
              result: { type: flow.collect, in: word, config: { name: word } }
            """.formatted(module))).forRun(Map.of());
        try (var connections = flow.connect(_ -> Optional.empty())) {
            return Flow.createParallel(Concurrency.of(2), flow.build(connections.and())).run(flow.input()).get("word");
        }
    }

    /** One JAR, with its library inside. */
    private void module(String type, String name, Path library, String jar) throws IOException
    {
        this.jar(jar, List.of(this.compiled(type, source(type, name, "Words.WORD"), Optional.of(library)), library), Map.of(DECLARED, "com.acme." + type));
    }

    private Path library(String word) throws IOException
    {
        /* Not a constant, which would be copied in the classes that use it */
        return this.compiled("Words", "package com.acme; public class Words { public static final String WORD = String.valueOf(\"%s\"); }".formatted(word), Optional.empty());
    }

    private static String source(String type, String name, String word)
    {
        return """
            package com.acme;

            import com.noleme.flow.*;
            import com.noleme.flow.actor.extractor.Extractor;
            import com.noleme.flow.actor.generator.*;
            import com.noleme.flow.connect.module.*;
            import com.noleme.flow.connect.module.settings.None;
            import com.noleme.flow.connect.module.type.*;
            import com.noleme.flow.slice.Slice;
            import java.util.*;

            public class %1$s implements FlowModule<%1$s.Client>
            {
                public record Client(String word) {}

                public ModuleName name() { return ModuleName.of("com.acme", "%2$s"); }
                public String description() { return "Says a word"; }
                public Class<Client> needs() { return Client.class; }
                public Optional<ConnectionType<Client, ?>> connection()
                {
                    return Optional.of(new ConnectionType<>("A word", None.class, (None _, com.noleme.flow.connect.module.secret.SecretResolver _) -> new Client(found())));
                }
                public List<NodeType<Client, ?>> types()
                {
                    return List.of(
                        NodeType.of("word", "A word", Word.class),
                        NodeType.of("found", "What the connection found, and the step", Found.class),
                        NodeType.of("in-a-slice", "The same, and what a stream and an accumulator found", InASlice.class)
                    );
                }

                public record Word() implements Extractor<String>
                {
                    public String extract() { return %3$s; }
                }

                public record Found(Client client) implements Extractor<List<String>>
                {
                    public List<String> extract() { return List.of(this.client.word(), found()); }
                }

                public static class InASlice extends Slice<FlowOut<List<String>>, FlowOut<List<String>>>
                {
                    protected FlowOut<List<String>> define(FlowOut<List<String>> words)
                    {
                        return words
                            .stream(all -> new IterableGenerator(all, found()))
                            .accumulate(all -> { var more = new ArrayList<String>(all); more.add(found()); return more; });
                    }
                }

                private record IterableGenerator(Iterator<String> all, Iterator<String> last) implements Generator<String>
                {
                    IterableGenerator(List<String> all, String last) { this(all.iterator(), List.of(last).iterator()); }
                    public Next<String> next() { return this.all.hasNext() ? Next.item(this.all.next()) : this.last.hasNext() ? Next.item(this.last.next()) : Next.end(); }
                }

                private static String found()
                {
                    try {
                        return (String) Class.forName("com.acme.Words", true, Thread.currentThread().getContextClassLoader()).getField("WORD").get(null);
                    }
                    catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                }
            }
            """.formatted(type, name, word);
    }

    /** The folder of its classes. */
    private Path compiled(String type, String source, Optional<Path> library) throws IOException
    {
        var made = Files.createTempDirectory(this.work, type);
        var file = Files.writeString(Files.createDirectory(made.resolve("src")).resolve(type + ".java"), source);
        var path = System.getProperty("java.class.path") + library.map(classes -> File.pathSeparator + classes).orElse("");
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-proc:none", "-cp", path, "-d", made.toString(), file.toString()));
        return made;
    }

    private void jar(String name, List<Path> classes, Map<String, String> texts) throws IOException
    {
        try (var out = new JarOutputStream(Files.newOutputStream(this.directory.resolve(name + ".jar")))) {
            for (var some : classes)
                try (var files = Files.walk(some)) {
                    for (var file : files.filter(one -> one.toString().endsWith(".class")).toList())
                    {
                        out.putNextEntry(new JarEntry(some.relativize(file).toString().replace('\\', '/')));
                        Files.copy(file, out);
                    }
                }
            for (var text : texts.entrySet())
            {
                out.putNextEntry(new JarEntry(text.getKey()));
                out.write(text.getValue().getBytes());
            }
        }
    }
}
