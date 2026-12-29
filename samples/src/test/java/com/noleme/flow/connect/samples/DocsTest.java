package com.noleme.flow.connect.samples;

import com.noleme.flow.connect.commons.FlowFile;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.graph.FlowTypes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Java that the documentation shows is a copy of the samples, so it compiles and does what the other tests check. Its flows in YAML
 * have the steps and the settings that there are.
 */
class DocsTest
{
    private static final Path ROOT = Path.of("..");
    private static final FlowTypes TYPES = new FlowTypes(FlowModule.all());
    private static final Pattern JAVA = Pattern.compile("```java\n(.*?)```", Pattern.DOTALL);
    private static final Pattern YAML = Pattern.compile("```yaml\n(.*?)```", Pattern.DOTALL);
    private static final Pattern JAVADOC = Pattern.compile("/\\*\\*.*?\\*/", Pattern.DOTALL);

    @ParameterizedTest @MethodSource("pages")
    void codeIsInTheSamples(Path page) throws Exception
    {
        var samples = new ArrayList<String>();
        for (var source : FlowFile.list("**.java").transform(Path.of("src/main/java")))
            samples.add(lines(JAVADOC.matcher(Files.readString(source)).replaceAll("")));

        for (var code : code(page))
            assertTrue(samples.stream().anyMatch(sample -> sample.contains(lines(code))), page + " has code that isn't in the samples:\n" + code);
    }

    /* Those of the playground also have its own steps, and settings of the application */
    @ParameterizedTest @MethodSource("pages")
    void flowsAreRight(Path page) throws Exception
    {
        if (page.getFileName().toString().contains("playground"))
            return;
        for (var yaml : blocks(YAML, page))
        {
            if (yaml.lines().noneMatch("steps:"::equals))
                continue;
            var flow = FlowDefinition.ofYaml(yaml);
            assertFalse(flow.steps().isEmpty(), page + " has a flow without steps:\n" + yaml);
            assertEquals(List.of(), TYPES.check(flow).problems(), page + " has a flow that is wrong:\n" + yaml);
        }
    }

    static List<Path> pages() throws Exception
    {
        var pages = new ArrayList<>(FlowFile.list("*.md").transform(ROOT.resolve("doc")));
        pages.add(ROOT.resolve("README.md"));
        return pages;
    }

    /* Otherwise the test above could pass on nothing */
    @Test
    void theDocsHaveCode() throws Exception
    {
        assertEquals(21, pages().size());
        assertFalse(code(ROOT.resolve("README.md")).isEmpty());
    }

    private static List<String> code(Path page) throws IOException
    {
        return blocks(JAVA, page);
    }

    private static List<String> blocks(Pattern language, Path page) throws IOException
    {
        return language.matcher(Files.readString(page)).results()
            .map(block -> block.group(1))
            .toList()
        ;
    }

    /* The docs don't indent the code as a class does */
    private static String lines(String code)
    {
        return code.lines()
            .map(String::strip)
            .filter(line -> !line.isEmpty())
            .collect(Collectors.joining("\n", "\n", "\n"))
        ;
    }
}
