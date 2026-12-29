package com.noleme.flow.playground;

import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.variable.VariableProvider;
import com.noleme.flow.playground.engine.workspace.WorkspaceStore;
import com.noleme.flow.playground.engine.workspace.Workspaces;
import com.noleme.flow.playground.sample.SampleWorld;
import io.quarkus.arc.All;
import io.quarkus.test.Mock;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

import java.util.List;

/** Has the application that the tests start reach the sample world, where its configuration leads to the services of compose.yaml. */
final class InSampleWorld
{
    @Produces
    @Singleton
    SampleWorld world() throws Exception
    {
        return new SampleWorld();
    }

    void stopping(@Disposes SampleWorld world) throws Exception
    {
        world.close();
    }

    @Mock
    @Produces
    @Singleton
    FlowTypes types(SampleWorld world, @All List<VariableProvider> variables)
    {
        return new FlowTypes(world.in(FlowModule.all()), variables);
    }

    @Mock
    @Produces
    @Singleton
    Workspaces workspaces(WorkspaceStore store, FlowTypes types, SampleWorld world)
    {
        return new Workspaces(store, types, world.connections());
    }

    @Mock
    @Produces
    @Singleton
    SecretResolver secrets(SampleWorld world)
    {
        return world.secrets();
    }
}
