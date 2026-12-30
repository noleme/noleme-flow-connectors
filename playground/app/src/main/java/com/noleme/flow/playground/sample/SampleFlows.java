package com.noleme.flow.playground.sample;

import com.noleme.flow.playground.engine.flow.Flows;
import com.noleme.flow.playground.engine.workspace.Badge;
import com.noleme.flow.playground.engine.workspace.ProvisionedWorkspaces;
import com.noleme.flow.playground.engine.workspace.Workspaces;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.Config;

import java.util.List;

/**
 * The flows that the configuration names. They are all read when the application starts, which one that is missing stops.
 */
@Singleton
public final class SampleFlows
{
    private final List<Blueprint> blueprints;

    SampleFlows(Blueprints blueprints, Config config)
    {
        this.blueprints = Lists.nearest(config, "playground.blueprints", blueprints.all()).stream()
            .map(listed -> {
                var file = FlowFile.read(listed.file());
                return new Blueprint(file.name(), listed.title(), file.yaml());
            })
            .toList()
        ;
    }

    /** Makes the workspaces that aren't there. */
    void started(@Observes StartupEvent event, Flows flows, Workspaces workspaces, ProvisionedWorkspaces provisioned, Config config)
    {
        provisioned.all().forEach((id, one) -> {
            if (!one.enabled())
                return;
            var files = Lists.nearest(config, "playground.workspaces." + id + ".flows", one.flows()).stream().map(FlowFile::read).toList();
            var connections = one.connections().map(file -> FlowFile.read(file).yaml()).orElse("");
            workspaces.provision(id, one.name(), one.description().orElse(""), one.badge().map(Badge::new).orElse(Badge.NONE), connections).ifPresent(made -> files.stream()
                /* A name is only for one flow, wherever it is */
                .filter(file -> flows.named(file.name()).isEmpty())
                .forEach(file -> flows.create(made.id(), file.name(), file.yaml()))
            );
        });
    }

    public List<Blueprint> blueprints()
    {
        return this.blueprints;
    }
}
