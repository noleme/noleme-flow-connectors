package com.noleme.flow.connect.commons.module;

import com.noleme.flow.connect.commons.HttpApi;
import com.noleme.flow.connect.commons.HttpSession;
import com.noleme.flow.connect.commons.slice.HttpFollowPages;
import com.noleme.flow.connect.commons.step.HttpGet;
import com.noleme.flow.connect.commons.step.HttpGetEach;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.type.ConnectionType;
import com.noleme.flow.connect.module.type.NodeType;

import java.util.List;
import java.util.Optional;

/**
 * What servers answer.
 */
public record HttpModule() implements FlowModule<HttpSession>
{
    @Override
    public ModuleName name()
    {
        return ModuleName.of(ModuleName.NOLEME, "http");
    }

    @Override
    public String description()
    {
        return "Calls web servers and APIs, page after page when an API has several.";
    }

    @Override
    public Optional<Pictogram> pictogram()
    {
        return Optional.of(new Pictogram("M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0zM3 12h18M12 3c-3 2.5-4 5.5-4 9s1 6.5 4 9c3-2.5 4-5.5 4-9s-1-6.5-4-9z"));
    }

    @Override
    public Class<HttpSession> needs()
    {
        return HttpSession.class;
    }

    @Override
    public Optional<ConnectionType<HttpSession, ?>> connection()
    {
        return Optional.of(new ConnectionType<>("An HTTP server or API", HttpApi.class, HttpApi::open));
    }

    @Override
    public List<NodeType<HttpSession, ?>> types()
    {
        return List.of(
            NodeType.of("get", "Fetches an address, and opens the answer", HttpGet.class),
            NodeType.of("get-each", "Fetches an address for each value, and opens the answer", HttpGetEach.class),
            NodeType.of("pages", "Follows the pages of an API, and streams their items", HttpFollowPages.class)
        );
    }
}
