package com.noleme.flow.playground.api;

import com.noleme.flow.connect.module.description.Inside;
import com.noleme.flow.connect.module.description.ModuleDescription;
import com.noleme.flow.playground.api.access.Access;
import com.noleme.flow.playground.engine.access.Role;
import com.noleme.flow.playground.engine.flow.Flows;
import com.noleme.flow.playground.engine.workspace.Workspace;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import org.jboss.resteasy.reactive.RestQuery;

import java.util.List;

/** What the flows of a workspace are made of, and whether a text is one. */
@Path("api")
@RunOnVirtualThread
public class ModuleResource
{
    private final Flows flows;
    private final Access access;

    public record Text(String yaml) {}
    record Part(String yaml, String step) {}
    /** @param name that of the flow */
    record Named(String yaml, String name) {}

    ModuleResource(Flows flows, Access access)
    {
        this.flows = flows;
        this.access = access;
    }

    @GET
    @Path("modules")
    public Answer<List<ModuleDescription>> modules(@RestQuery @DefaultValue(Workspace.DEFAULT) String workspace)
    {
        this.access.check(Role.VIEWER, workspace);
        return Answer.of(this.flows.modules(workspace));
    }

    @POST
    @Path("check")
    public Answer<Flows.CheckedText> check(@RestQuery @DefaultValue(Workspace.DEFAULT) String workspace, Text text)
    {
        this.access.check(Role.VIEWER, workspace);
        return Answer.of(this.flows.check(workspace, text.yaml()));
    }

    @POST
    @Path("java")
    public Answer<Flows.JavaText> java(@RestQuery @DefaultValue(Workspace.DEFAULT) String workspace, Named flow)
    {
        this.access.check(Role.VIEWER, workspace);
        return Answer.of(this.flows.java(workspace, flow.name(), flow.yaml()));
    }

    /** What a step is made of. */
    @POST
    @Path("inside")
    public Answer<Inside> inside(@RestQuery @DefaultValue(Workspace.DEFAULT) String workspace, Part part)
    {
        this.access.check(Role.VIEWER, workspace);
        return Answer.of(this.flows.inside(workspace, part.yaml(), part.step()));
    }
}
