package com.noleme.flow.connect.samples;

import com.noleme.flow.connect.commons.FlowFile;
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
 * The Java that the documentation shows is a copy of the samples, so it compiles and does what the other tests check.
 */
class DocsTest
{
    private static final Path ROOT = Path.of("..");
    private static final Pattern JAVA = Pattern.compile("```java\n(.*?)```", Pattern.DOTALL);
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
        assertEquals(11, pages().size());
        assertFalse(code(ROOT.resolve("README.md")).isEmpty());
    }

    private static List<String> code(Path page) throws IOException
    {
        return JAVA.matcher(Files.readString(page)).results()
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
