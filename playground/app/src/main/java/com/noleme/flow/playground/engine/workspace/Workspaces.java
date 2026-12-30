package com.noleme.flow.playground.engine.workspace;

import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.FlowDefinition.Connection;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.playground.engine.Absent;
import com.noleme.flow.playground.engine.Conflict;
import com.noleme.flow.playground.engine.InvalidName;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Keeps the workspaces, and tells which connections their flows share.
 */
public final class Workspaces
{
    private final WorkspaceStore store;
    private final FlowTypes types;
    private final Map<String, Connection> provisioned;

    /**
     * @param provisioned those that the application is started with, for all workspaces. Nobody can change them here, and those of the default workspace hide them
     */
    public Workspaces(WorkspaceStore store, FlowTypes types, Map<String, Connection> provisioned)
    {
        this.store = store;
        this.types = types;
        this.provisioned = new TreeMap<>(provisioned);
    }

    /** The default one first, then by name. */
    public List<Workspace> all()
    {
        return this.store.all();
    }

    /** @throws Absent if there is none */
    public Workspace get(String id)
    {
        return this.store.find(id).orElseThrow(() -> Absent.workspace(id));
    }

    /**
     * @throws Conflict if there is one whose first name was the same
     * @throws InvalidName if it can't be a name
     */
    public Workspace create(String name, String description)
    {
        var id = idOf(name);
        return this.store.create(id, name, description, Badge.NONE, "", false).orElseThrow(() -> new Conflict("There is already a workspace " + id));
    }

    /** Makes one that the configuration describes, with its connections. Empty if there is one with that id. */
    public Optional<Workspace> provision(String id, String name, String description, Badge badge, String yaml)
    {
        return this.store.create(id, name, description, badge, yaml, true);
    }

    /**
     * Its connections can have problems, which are told to each flow that uses them.
     *
     * @param edited the version that was changed
     * @throws Conflict if someone saved another one since
     * @throws InvalidFlow if the text can't be read
     */
    public Workspace save(String id, long edited, String name, String description, Badge badge, String yaml)
    {
        InvalidName.checked(name);
        read(yaml);
        this.get(id);
        return this.store.save(id, edited, name, description, badge, yaml).orElseThrow(() -> new Conflict("This workspace was saved by someone else since version " + edited));
    }

    /** @throws Conflict if it still has flows, or if it is the default one */
    public void delete(String id)
    {
        this.get(id);
        if (!this.store.delete(id))
            throw new Conflict(id.equals(Workspace.DEFAULT) ? "The default workspace can't be deleted" : "This workspace still has flows: move them or delete them first");
    }

    /** @throws Absent if there is none */
    public Shared shared(String id)
    {
        return this.shared(id, read(this.get(id).yaml()));
    }

    /**
     * What a text would share if it was saved.
     *
     * @throws InvalidFlow if it can't be read
     */
    public List<Reachable> check(String id, String yaml)
    {
        var shared = this.shared(id, read(yaml));
        return shared.all().entrySet().stream()
            .map(one -> new Reachable(one.getKey(), one.getValue().type(), one.getValue().config(), shared.scopeOf(one.getKey()), this.types.check(one.getValue())))
            .toList()
        ;
    }

    private Shared shared(String id, Map<String, Connection> own)
    {
        var isDefault = id.equals(Workspace.DEFAULT);
        return new Shared(this.provisioned, isDefault ? own : read(this.get(Workspace.DEFAULT).yaml()), isDefault ? Map.of() : own);
    }

    private static String idOf(String name)
    {
        return InvalidName.checked(name).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "-").replaceAll("-$", "");
    }

    private static Map<String, Connection> read(String yaml)
    {
        var text = FlowDefinition.ofYaml(yaml);
        if (!text.steps().isEmpty())
            throw new InvalidFlow(List.of(Problem.ofFlow("A workspace can only have connections, not steps")));
        return text.connections();
    }
}
