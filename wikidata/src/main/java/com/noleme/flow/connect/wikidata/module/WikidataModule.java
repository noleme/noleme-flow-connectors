package com.noleme.flow.connect.wikidata.module;

import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.type.ConnectionType;
import com.noleme.flow.connect.module.type.NodeType;
import com.noleme.flow.connect.wikidata.Wikidata;
import com.noleme.flow.connect.wikidata.WikidataProperties;
import com.noleme.flow.connect.wikidata.step.WikidataFindItems;
import com.noleme.flow.connect.wikidata.step.WikidataFollowLinks;
import com.noleme.flow.connect.wikidata.step.WikidataQuery;
import com.noleme.flow.connect.wikidata.step.WikidataReadItems;
import com.noleme.flow.connect.wikidata.step.WikidataSearch;

import java.util.List;
import java.util.Optional;

/**
 * What Wikidata knows, without a query language for what is asked the most.
 */
public record WikidataModule() implements FlowModule<Wikidata>
{
    @Override
    public ModuleName name()
    {
        return ModuleName.of(ModuleName.NOLEME, "wikidata");
    }

    @Override
    public String description()
    {
        return "Reads [Wikidata](https://www.wikidata.org), the free knowledge base with over 100 million items.\n\n- Everything has an id: `Q90` is Paris, and `P1082` is the population. `wikidata.search` finds them from a name.\n- Turn the rows into a table with `dflib.table`, then draw them with the `chart` steps. `chart.network` draws the links of `wikidata.links`.\n- Scholarly articles aren't there: they have [their own service](https://query-scholarly-next.wikidata.org).";
    }

    @Override
    public Optional<Pictogram> pictogram()
    {
        return Optional.of(new Pictogram("M3 6v12M6 6v12M10 6v12M13 6v12M17 6v12M21 6v12"));
    }

    @Override
    public Class<Wikidata> needs()
    {
        return Wikidata.class;
    }

    @Override
    public Optional<ConnectionType<Wikidata, ?>> connection()
    {
        return Optional.of(new ConnectionType<>("Wikidata, or another service with its data", WikidataProperties.class, WikidataProperties::open));
    }

    @Override
    public List<NodeType<Wikidata, ?>> types()
    {
        return List.of(
            NodeType.of("search", "Finds items or properties by their name, the best matches first", WikidataSearch.class),
            NodeType.of("find", "Finds the items that match, such as the cities of a country, with the properties you choose", WikidataFindItems.class),
            NodeType.of("read", "Reads the properties of items, from their ids", WikidataReadItems.class),
            NodeType.of("links", "Follows the links of items to others, such as the parents of a person, then theirs", WikidataFollowLinks.class),
            NodeType.of("query", "Runs a query in SPARQL, and returns its rows", WikidataQuery.class)
        );
    }
}
