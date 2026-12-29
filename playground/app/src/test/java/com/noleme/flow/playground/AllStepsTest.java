package com.noleme.flow.playground;

import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.description.ModuleDescription;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.module.internal.step.MadeClass;
import com.noleme.flow.playground.module.shop.ShopModule;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The page of the documentation that lists all the steps has what the modules declare.
 */
class AllStepsTest
{
    private static final Path PAGE = Path.of("../../doc/16-all-steps.md");
    private static final Path EXPECTED = Path.of("target/16-all-steps.md");

    @Test
    void theDocsListAllTheSteps() throws Exception
    {
        var page = Files.readString(PAGE);
        var core = new FlowTypes(List.of()).describe().getFirst();
        var expected = page.substring(0, page.indexOf("\n## ") + 1)
            + section(core, FlowTypes.FLOW) + "\n" + sections("com.noleme.flow.connect.")
            + "\n# Only in the Playground\n\n" + sections("com.noleme.flow.playground.module.");
        Files.writeString(EXPECTED, expected);
        assertEquals(expected, page, "Copy " + EXPECTED.toAbsolutePath().normalize() + " to doc/");
    }

    /* The shop is an example, which comes with the demo */
    private static String sections(String packages)
    {
        return FlowModule.all().stream()
            .filter(module -> module.getClass().getName().startsWith(packages) && !(module instanceof ShopModule))
            .map(module -> section(new FlowTypes(List.of(module)).describe().getLast(), module))
            .collect(Collectors.joining("\n"))
        ;
    }

    private static String section(ModuleDescription module, FlowModule<?> declared)
    {
        var classes = new HashMap<String, String>();
        declared.types().forEach(type -> type.step().ifPresent(step -> classes.put(type.name(), nameOf(step.made()))));
        declared.wrappers().forEach(wrapper -> classes.put(wrapper.name(), nameOf(wrapper.made())));

        var steps = new LinkedHashMap<String, JsonNode>();
        module.types().forEach(type -> steps.put(type.type(), type.settings()));
        module.wrappers().forEach(wrapper -> steps.put(wrapper.wrapper(), wrapper.settings()));

        var name = module.name();
        var text = new StringBuilder("## " + name + "\n\n" + module.description().split("\n\n")[0] + "\n\n| Step | What it does | In Java |\n|---|---|---|\n");
        Stream.concat(
            module.types().stream().map(type -> Map.entry(type.type(), type.description())),
            module.wrappers().stream().map(wrapper -> Map.entry(wrapper.wrapper(), wrapper.description()))
        ).forEach(step -> text.append(row(code(step.getKey()), step.getValue(), classes.getOrDefault(step.getKey().substring(name.length() + 1), ""))));

        /* Steps that have the same settings are told once */
        var settings = new LinkedHashMap<List<Setting>, List<String>>();
        steps.forEach((step, schema) -> settings.computeIfAbsent(settings("", schema), _ -> new ArrayList<>()).add(code(step)));
        settings.remove(List.of());
        if (!settings.isEmpty())
            text.append("\n### Settings of `" + name + "`\n\n| Step | Setting | What it is | Default |\n|---|---|---|---|\n");
        settings.forEach((own, of) -> {
            for (var setting : own)
                text.append(row(setting == own.getFirst() ? String.join(", ", of) : "", setting.name(), setting.description(), setting.byDefault()));
        });

        module.connection().ifPresent(connection -> {
            text.append("\n### Connections of `" + name + "`\n\n| Setting | What it is | Default |\n|---|---|---|\n");
            settings("", connection.settings()).forEach(setting -> text.append(row(setting.name(), setting.description(), setting.byDefault())));
        });
        return text.toString();
    }

    private record Setting(String name, String description, String byDefault) {}

    /** Those of a schema, each followed by those that are inside of it. */
    private static List<Setting> settings(String before, JsonNode schema)
    {
        var required = schema.path("required").valueStream().map(JsonNode::asString).toList();
        return schema.path("properties").propertyStream().flatMap(property -> {
            var name = before + property.getKey();
            var setting = property.getValue();
            var isSecret = setting.path("properties").propertyNames().equals(Set.of("secret"));
            var itself = new Setting(
                required.contains(property.getKey()) ? "**" + code(name) + "**" : code(name),
                description(setting, isSecret),
                setting.has("default") ? code(setting.path("default").isString() ? setting.path("default").asString() : setting.path("default").toString()) : ""
            );
            var inside = isSecret ? List.<Setting>of() : Stream.concat(settings(name + ".", setting).stream(), settings(name + "[].", setting.path("items")).stream()).toList();
            return Stream.concat(Stream.of(itself), inside.stream());
        }).toList();
    }

    private static String description(JsonNode setting, boolean isSecret)
    {
        var description = new ArrayList<String>();
        description.add(setting.path("description").asString(""));
        if (isSecret)
            description.add("A secret: `{ secret: NAME }`");
        var choices = setting.has("enum") ? setting.path("enum") : setting.path("items").path("enum");
        /* Some descriptions tell what each one does */
        if (choices.valueStream().anyMatch(choice -> !description.getFirst().contains(code(choice.asString()))))
            description.add((setting.has("enum") ? "One of " : "Any of ") + choices.valueStream().map(choice -> code(choice.asString())).collect(Collectors.joining(", ")));
        setting.path("oneOf").forEach(one -> description.add(alternative(one)));
        return description.stream().filter(sentence -> !sentence.isBlank()).collect(Collectors.joining(". ")).replace("?. ", "? ");
    }

    /** One of the records that a setting can be, told apart by the setting that is always the same in it. */
    private static String alternative(JsonNode schema)
    {
        var kind = schema.path("properties").propertyStream().filter(property -> property.getValue().has("const")).findFirst().orElseThrow();
        var others = settings("", schema).stream().map(Setting::name).filter(name -> !name.contains(code(kind.getKey())) && !name.contains(".")).collect(Collectors.joining(", "));
        return code(kind.getKey() + ": " + kind.getValue().path("const").asString()) + " takes " + others;
    }

    private static String nameOf(MadeClass made)
    {
        return code(made.constructor().getDeclaringClass().getSimpleName());
    }

    private static String code(String text)
    {
        return "`" + text + "`";
    }

    private static String row(String... cells)
    {
        return Arrays.stream(cells).map(cell -> cell.replace("|", "\\|").replaceAll("\\s*\n+\\s*", " ")).collect(Collectors.joining(" | ", "| ", " |\n"));
    }
}
