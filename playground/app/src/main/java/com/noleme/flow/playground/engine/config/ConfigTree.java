package com.noleme.flow.playground.engine.config;

import com.noleme.flow.connect.module.definition.Formats;
import io.smallrye.config.NameIterator;
import tools.jackson.databind.node.ObjectNode;

import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * A part of the application's configuration as it is in its file, for settings that only their reader knows.
 */
public final class ConfigTree
{
    private static final Pattern ITEM = Pattern.compile("(.+)\\[(\\d{1,4})]");

    private ConfigTree() {}

    /** @param settings by their names in the configuration, such as {@code letters.sites[0]} */
    public static ObjectNode of(Map<String, String> settings)
    {
        var tree = Formats.JSON.createObjectNode();
        /* They come in no order */
        new TreeMap<>(settings).forEach((name, value) -> put(tree, new NameIterator(name), value));
        return tree;
    }

    private static void put(ObjectNode node, NameIterator name, String value)
    {
        var segment = name.getNextSegment();
        name.next();
        var item = ITEM.matcher(segment);
        if (item.matches())
            putItem(node, item.group(1), Integer.parseInt(item.group(2)), name, value);
        else if (name.hasNext())
            put(node.withObjectProperty(segment), name, value);
        else
            node.put(segment, value);
    }

    private static void putItem(ObjectNode node, String key, int index, NameIterator rest, String value)
    {
        var list = node.withArrayProperty(key);
        while (list.size() <= index)
            list.addNull();
        if (!rest.hasNext())
            list.set(index, value);
        else
        {
            if (list.get(index).isNull())
                list.set(index, Formats.JSON.createObjectNode());
            put((ObjectNode) list.get(index), rest, value);
        }
    }
}
