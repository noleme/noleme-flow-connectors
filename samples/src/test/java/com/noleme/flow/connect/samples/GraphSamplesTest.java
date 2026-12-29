package com.noleme.flow.connect.samples;

import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.item.Items;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GraphSamplesTest
{
    @TempDir
    private Path dir;

    /* The first flow of the page of the documentation */
    @Test
    void aFileIsAFlow() throws Exception
    {
        Files.writeString(this.dir.resolve("orders-2026-12-23.csv"), "id,customer,amount\n1,ada,1500\n2,bob,200\n3,ada,2000\n");
        var file = this.write(yaml("doc/13-flow-files.md").replace("/data/shop", this.dir.toString()));

        assertEquals(List.of(), GraphSamples.check(file));
        var output = GraphSamples.run(file, Map.of("day", "2026-12-23"), _ -> Optional.empty());
        assertEquals("[{customer=ada, total=3500}, {customer=bob, total=200}]", Items.rows(output.get("totals")).orElseThrow().all().toString());
        assertThrows(InvalidFlow.class, () -> GraphSamples.run(file, Map.of(), _ -> Optional.empty()));
    }

    @Test
    void aFileHasTheStepsOfAnyLibrary() throws Exception
    {
        var file = this.write("""
            steps:
              hello: { type: com.acme.calls.greeting, config: { name: ada, times: 2 } }
              said:  { type: flow.collect, in: hello, config: { name: said } }
            """);
        assertEquals("hello ada\nhello ada\n", GraphSamples.run(file, Map.of(), _ -> Optional.empty()).get("said"));
    }

    @Test
    void whatIsWrongIsTold() throws Exception
    {
        var problems = GraphSamples.check(this.write("steps: { hello: { type: com.acme.calls.greeting, config: { times: many } } }"));
        assertTrue(problems.toString().contains("hello times"), problems.toString());
    }

    @Test
    void aFlowCanBeAStep() throws Exception
    {
        Files.writeString(this.dir.resolve("a.txt"), "hello");
        var flows = Map.of(
            "greeting", FlowDefinition.ofYaml("""
                steps:
                  name: { type: flow.input-string, config: { key: name } }
                  file: { type: files.read, in: name }
                  line: { type: commons.lines, in: file }
                  said: { type: flow.collect-all, in: line, config: { name: said } }
                """),
            "greetings", FlowDefinition.ofYaml("""
                steps:
                  hello:  { type: flows.greeting, config: { name: a.txt } }
                  result: { type: flow.collect, in: hello.said, config: { name: result } }
                """)
        );
        var folder = FlowDefinition.ofYaml("connections: { folder: { type: files, config: { path: '" + this.dir + "' } } }").connections();
        assertEquals("[hello]", GraphSamples.runOne("greetings", flows, folder, _ -> Optional.empty()).get("result").toString());
    }

    @Test
    void aRunIsFollowed() throws Exception
    {
        var file = this.write("""
            steps:
              texts:  { type: flow.list, config: { items: ["1", "one", "2"] } }
              text:   { type: flow.each, in: texts }
              open:   { type: commons.open-text, in: text }
              number: { type: commons.parse-json, in: open, nonFatal: true }
              shown:  { type: flow.sample, in: number, config: { name: numbers } }
            """);
        var log = new ArrayList<String>();
        GraphSamples.follow(file, new GraphSamples.Followed(log::add, new AtomicBoolean()), _ -> Optional.empty());
        assertEquals(3, log.size(), log.toString());
        assertEquals("numbers: 1", log.get(0));
        assertTrue(log.get(1).startsWith("number left out "), log.toString());
        assertEquals("numbers: 2", log.get(2));

        log.clear();
        GraphSamples.follow(file, new GraphSamples.Followed(log::add, new AtomicBoolean(true)), _ -> Optional.empty());
        assertEquals(List.of(), log);
    }

    @Test
    void eachConnectorHasItsModules()
    {
        assertEquals(
            List.of("agent", "archive", "com.acme.calls", "commons", "crawl", "dflib", "files", "http", "jdbc", "kafka", "resilience", "s3", "tablesaw", "wikidata"),
            FlowModule.all().stream().map(module -> module.name().inFiles()).toList()
        );
    }

    private Path write(String yaml) throws Exception
    {
        return Files.writeString(this.dir.resolve("flow.yaml"), yaml);
    }

    private static String yaml(String page) throws Exception
    {
        var text = Files.readString(Path.of("..", page));
        var start = text.indexOf("```yaml\n") + 8;
        return text.substring(start, text.indexOf("```", start));
    }
}
