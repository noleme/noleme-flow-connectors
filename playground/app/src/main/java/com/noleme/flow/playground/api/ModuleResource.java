package com.noleme.flow.playground.api;

import com.noleme.flow.connect.module.description.Inside;
import com.noleme.flow.connect.module.description.ModuleDescription;
import com.noleme.flow.connect.module.description.VariableDescription;
import com.noleme.flow.connect.module.variable.RunContext;
import com.noleme.flow.connect.module.variable.VariableRegistry;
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

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

/** What the flows of a workspace are made of, and whether a text is one. */
@Path("api")
@RunOnVirtualThread
public class ModuleResource
{
    private final Flows flows;
    private final VariableRegistry variables;
    private final Access access;

    public record Text(String yaml) {}
    record Part(String yaml, String step) {}
    /**
     * @param name what the class is named after
     * @param flow the id of the one that it is the text of
     */
    record Named(String yaml, String name, Optional<String> flow) {}

    ModuleResource(Flows flows, VariableRegistry variables, Access access)
    {
        this.flows = flows;
        this.variables = variables;
        this.access = access;
    }

    @GET
    @Path("modules")
    public Answer<List<ModuleDescription>> modules(@RestQuery @DefaultValue(Workspace.DEFAULT) String workspace)
    {
        this.access.check(Role.VIEWER, workspace);
        return Answer.of(this.flows.modules(workspace));
    }

    /** What any setting can use beside the inputs. */
    @GET
    @Path("variables")
    public Answer<List<VariableDescription>> variables()
    {
        return Answer.of(this.variables.describe());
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
        var known = flow.flow().flatMap(this.flows::find).filter(one -> one.workspace().equals(workspace)).map(one -> one.at(ZonedDateTime.now())).orElseGet(RunContext::now);
        return Answer.of(this.flows.java(workspace, flow.name(), flow.yaml(), known));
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
