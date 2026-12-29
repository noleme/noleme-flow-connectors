package com.noleme.flow.connect.module;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.noleme.flow.Flow;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.connect.module.item.Rows;
import com.noleme.flow.connect.module.item.RowsReader;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.type.NodeType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ModulesTest
{
    /* Those of the services of these tests, which aren't in this order there. One of them can't be loaded */
    @Test
    void modulesAreFoundByTheirName()
    {
        assertEquals(List.of("calls", "com.acme.crm"), FlowModule.all().stream().map(module -> module.name().inFiles()).toList());
    }

    @Test
    void aFileNamesTheModuleOfSomeoneElseInFull() throws Exception
    {
        var types = new FlowTypes(FlowModule.all());
        var flow = FlowDefinition.ofYaml("""
            steps:
              ada:    { type: com.acme.crm.contact, config: { name: ada } }
              result: { type: flow.collect, in: ada, config: { name: result } }
            """);
        assertEquals(List.of(), types.check(flow).problems());
        assertEquals("ada, by ;", Flow.createPipeline(types.check(flow).build()).run().get("result"));

        var unknown = FlowDefinition.ofYaml("steps: { ada: { type: crm.contact, config: { name: ada } } }");
        assertEquals(1, types.check(unknown).problems().size());
    }

    @Test
    void aNameIsWrittenInOneWay()
    {
        assertEquals("s3", ModuleName.of(ModuleName.NOLEME, "s3").inFiles());
        for (var namespace : List.of("", "acme", "com.", "Com.acme", "com acme"))
            assertThrows(IllegalArgumentException.class, () -> ModuleName.of(namespace, "crm"), namespace);
        for (var name : List.of("", "a.b", "Crm", "1s3"))
            assertThrows(IllegalArgumentException.class, () -> ModuleName.of("com.acme", name), name);
    }

    @Test
    void aSeparatorIsOneCharacter() throws Exception
    {
        var types = new FlowTypes(List.of(new Contacts()));
        for (var wrong : List.of(";;", "", "5"))
        {
            var flow = FlowDefinition.ofYaml("steps: { ada: { type: com.acme.crm.contact, config: { name: ada, separator: " + (wrong.equals("5") ? wrong : '"' + wrong + '"') + " } } }");
            assertEquals(List.of("ada separator: takes one character, and is given " + wrong), types.check(flow).problems().stream().map(Object::toString).toList());
        }
    }

    @Test
    void anyTableIsReadAsRows()
    {
        var grid = new Grid(List.of("a", "b", "c"));
        assertEquals(3, Items.rows(grid).orElseThrow().howMany());
        assertEquals(List.of(Map.of("cell", "a")), Items.rows(grid).orElseThrow().first().apply(1));
        assertEquals("[{\"cell\":\"a\"},{\"cell\":\"b\"},{\"cell\":\"c\"}]", Items.json(grid).toString());
        assertEquals(3, Items.each(grid).size());
        assertEquals(List.of(1, 2), Items.each(List.of(1, 2)));
        assertEquals(List.of("alone"), Items.each("alone"));
        assertEquals(Optional.empty(), Items.rows(List.of(1, 2)));
    }

    @Test
    void whatTwoItemsNameTheSameIsKept()
    {
        var order = Items.merged(Items.fields(Map.of("name", "order")), Items.fields(Map.of("name", "ada")));
        assertEquals("{\"name\":\"order\",\"other_name\":\"ada\"}", Items.merged(order, Items.fields(Map.of("name", "ada"))).toString());
        assertEquals("{\"name\":\"order\",\"other_name\":\"ada\",\"other_other_name\":\"hammer\"}", Items.merged(order, Items.fields(Map.of("name", "hammer"))).toString());
    }

    /** Of someone else. */
    public record Contacts() implements FlowModule<None>
    {
        public record Contact(String name, @JsonProperty(defaultValue = ";") char separator) implements Extractor<String>
        {
            @Override
            public String extract()
            {
                return this.name + ", by " + this.separator;
            }
        }

        @Override
        public ModuleName name()
        {
            return ModuleName.of("com.acme", "crm");
        }

        @Override
        public String description()
        {
            return "Of a test";
        }

        @Override
        public Class<None> needs()
        {
            return None.class;
        }

        @Override
        public List<NodeType<None, ?>> types()
        {
            return List.of(NodeType.of("contact", "A contact", Contact.class));
        }
    }

    public record Calls() implements FlowModule<None>
    {
        @Override
        public ModuleName name()
        {
            return ModuleName.of(ModuleName.NOLEME, "calls");
        }

        @Override
        public String description()
        {
            return "Of a test";
        }

        @Override
        public Class<None> needs()
        {
            return None.class;
        }

        @Override
        public List<NodeType<None, ?>> types()
        {
            return List.of();
        }
    }

    /** Stands for a module, and a reader of tables, whose library isn't there. */
    public static final class Broken implements RowsReader
    {
        public Broken()
        {
            throw new NoClassDefFoundError("its library");
        }

        @Override
        public Optional<Rows> read(Object value)
        {
            return Optional.empty();
        }
    }

    /** Stands for the table of a library. */
    private record Grid(List<String> cells) {}

    public static final class Grids implements RowsReader
    {
        @Override
        public Optional<Rows> read(Object value)
        {
            return value instanceof Grid(var cells)
                ? Optional.of(new Rows(cells.size(), most -> cells.stream().limit(most).map(cell -> Map.<String, Object>of("cell", cell)).toList()))
                : Optional.empty()
            ;
        }
    }
}
