package com.noleme.flow.connect.agent.tool;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * An MCP server, whose tools an agent can use. It is called from here.
 *
 * @param headers sent with each request, such as {@code Authorization} for a token
 * @param tools the only ones that the agent can use. All of them by default
 * @param timeout for each call of a tool
 */
public record AgentServer(String name, URI address, Map<String, String> headers, Optional<List<String>> tools, Duration timeout)
{
    private static final Pattern NAME = Pattern.compile("[a-zA-Z0-9_-]+");

    public AgentServer
    {
        if (!NAME.matcher(name).matches())
            throw new IllegalArgumentException(name + " can't be the name of a server: it takes letters, digits, - and _");
        if (address.getHost() == null || !List.of("http", "https").contains(String.valueOf(address.getScheme())))
            throw new IllegalArgumentException("the address of the server " + name + " has to start with http:// or https://");
        headers = Map.copyOf(headers);
        tools = tools.map(List::copyOf);
    }

    /** Without the headers: this ends up in logs, and they can have a token. */
    @Override
    public String toString()
    {
        return this.name + " (" + this.address + ")";
    }
}
