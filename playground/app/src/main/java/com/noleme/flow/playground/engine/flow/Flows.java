package com.noleme.flow.playground.engine.flow;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.noleme.flow.connect.module.code.JavaCode;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.FlowDefinition.Change;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.description.Inside;
import com.noleme.flow.connect.module.description.ModuleDescription;
import com.noleme.flow.connect.module.description.RunInput;
import com.noleme.flow.connect.module.graph.Checked;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.module.graph.OpenConnections;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.variable.RunContext;
import com.noleme.flow.playground.engine.Absent;
import com.noleme.flow.playground.engine.Conflict;
import com.noleme.flow.playground.engine.InvalidName;
import com.noleme.flow.playground.engine.Page;
import com.noleme.flow.playground.engine.flow.SavedFlow.Place;
import com.noleme.flow.playground.engine.flow.SavedFlow.Version;
import com.noleme.flow.playground.engine.library.LibraryFinder;
import com.noleme.flow.playground.engine.workspace.Reachable;
import com.noleme.flow.playground.engine.workspace.Reachable.Scope;
import com.noleme.flow.playground.engine.workspace.Shared;
import com.noleme.flow.playground.engine.workspace.Workspaces;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Keeps flows, and tells what a text says.
 */
public final class Flows
{
    private final FlowStore store;
    private final FlowTypes types;
    private final Workspaces workspaces;
    private final SecretResolver secrets;
    private final FlowProperties properties;
    /* By id, for a check not to read all of them again */
    private final Cache<Revision, Optional<FlowDefinition>> parsed = Caffeine.newBuilder().maximumSize(1_000).expireAfterAccess(Duration.ofHours(1)).build();

    public Flows(FlowStore store, FlowTypes types, Workspaces workspaces, SecretResolver secrets, FlowProperties properties)
    {
        this.store = store;
        this.types = types;
        this.workspaces = workspaces;
        this.secrets = secrets;
        this.properties = properties;
    }

    public List<SavedFlow> all()
    {
        return this.store.all();
    }

    /** @throws Absent if there is none */
    public Page<SavedFlow> in(String workspace, FlowStore.Filter filter, FlowStore.Sort sort, Page.Order order, Page.Wanted wanted)
    {
        return this.store.in(this.workspaces.get(workspace).id(), filter, sort, order, wanted);
    }

    public Optional<SavedFlow> find(String id)
    {
        return this.store.find(id);
    }

    /** The one that others use as {@code flows.NAME}. */
    public Optional<SavedFlow> named(String name)
    {
        return this.store.named(name);
    }

    /** The latest first. */
    public List<Version> versions(String id)
    {
        return this.store.versions(id);
    }

    public Optional<String> text(String id, long version)
    {
        return this.store.text(id, version);
    }

    /**
     * @throws Conflict if the name is taken, in any workspace
     * @throws InvalidName if it can't be a name
     * @throws Absent if there is none
     */
    public SavedFlow create(String workspace, String name, String yaml)
    {
        var id = this.workspaces.get(workspace).id();
        return this.store.create(id, InvalidName.checked(name), yaml).orElseThrow(() -> taken(name));
    }

    /**
     * One to look at, to change and to run before it has a name. No other flow can use it until {@link #name} gives it one.
     *
     * @throws InvalidName if it can't be a title
     * @throws Absent if there is none
     */
    public SavedFlow open(String workspace, String title, String yaml)
    {
        return this.store.open(this.workspaces.get(workspace).id(), InvalidName.checkedTitle(title), yaml);
    }

    /**
     * Saves for the first time one that has no name. It is shown under that name from then on. Empty if it isn't there.
     *
     * @throws Conflict if the name is taken, in any workspace, or if the flow has one
     * @throws InvalidName if it can't be a name
     */
    public Optional<SavedFlow> name(String id, String name, String yaml)
    {
        var saved = this.store.name(id, InvalidName.checked(name), yaml);
        if (saved.isEmpty())
            this.store.find(id).ifPresent(flow -> {
                throw flow.name().map(former -> new Conflict("This flow was saved in the meantime, as " + former)).orElseGet(() -> taken(name));
            });
        return saved;
    }

    private static Conflict taken(String name)
    {
        return new Conflict("There is already a flow named " + name + ", maybe in another workspace");
    }

    /**
     * It keeps its name, its versions and its runs. Those that used it as a step may not find it from there. False if it isn't there.
     *
     * @throws Absent if there is none
     */
    public boolean move(String id, String workspace)
    {
        return this.store.move(id, this.workspaces.get(workspace).id());
    }

    /**
     * Shows it as something else. Its name stays, and so do the flows that use it by its name. False if it isn't there.
     *
     * @throws InvalidName if it can't be a title
     */
    public boolean rename(String id, String title)
    {
        return this.store.rename(id, InvalidName.checkedTitle(title));
    }

    /**
     * A flow that has problems can be saved: it is still being written.
     *
     * @param edited the version that the new text was made from
     * @throws Conflict if someone saved another one since, or if the flow has no name yet
     */
    public Optional<SavedFlow> save(String id, long edited, String yaml)
    {
        if (edited < 1)
            throw new Conflict("This flow has no name yet: its first save gives it one");
        var saved = this.store.save(id, edited, yaml);
        if (saved.isEmpty() && this.store.find(id).isPresent())
            throw new Conflict("This flow was saved by someone else since version " + edited);
        return saved;
    }

    /** False if the flow isn't there. This makes no version: the last one to move a step wins. */
    public boolean arrange(String id, Map<String, Place> layout)
    {
        return this.store.arrange(id, layout);
    }

    /**
     * With its versions and its activations. False if it isn't there.
     *
     * @throws Conflict if it is running, or about to
     */
    public boolean delete(String id)
    {
        if (this.store.delete(id))
        {
            return true;
        }
        if (this.store.find(id).isPresent())
            throw new Conflict("This flow is running: stop it first");
        return false;
    }

    /**
     * @param workspace the id of the one that the flow is in, whose connections and flows it can use
     */
    public CheckedText check(String workspace, String yaml)
    {
        var shared = this.workspaces.shared(workspace);
        try {
            FlowDefinition flow = FlowDefinition.ofYaml(yaml);
            var whole = this.types(workspace, shared).check(flow.within(shared.all()));
            var connections = whole.definition().connections().entrySet().stream()
                .map(one -> new Reachable(
                    one.getKey(), one.getValue().type(), one.getValue().config(),
                    flow.connections().containsKey(one.getKey()) ? Scope.FLOW : shared.scopeOf(one.getKey()),
                    this.types.check(one.getValue())
                ))
                .toList()
            ;
            return new CheckedText(Optional.of(flow), this.problems(whole), whole.inputs(), connections);
        }
        catch (InvalidFlow e) {
            return new CheckedText(Optional.empty(), e.problems(), List.of(), List.of());
        }
    }

    /**
     * As a class, which has the connections that the flow shares. The steps of the playground itself are comments there.
     *
     * @param name what the class is named after
     * @param known what its variables tell of the flow
     */
    public JavaText java(String workspace, String name, String yaml, RunContext known)
    {
        try {
            return switch (this.read(workspace, yaml).toJava(name, Flows::isOfPlayground, known)) {
                case JavaCode.Written(var className, var text) -> new JavaText(Optional.of(className), Optional.of(text), List.of());
                case JavaCode.Refused(var problems) -> new JavaText(Optional.empty(), Optional.empty(), problems);
            };
        }
        catch (InvalidFlow e) {
            return new JavaText(Optional.empty(), Optional.empty(), e.problems());
        }
    }

    /** No library has the classes of the playground, such as those of its charts. */
    private static boolean isOfPlayground(Class<?> type)
    {
        return type.getPackageName().startsWith("com.noleme.flow.playground.");
    }

    public Stamp stamp(SavedFlow flow)
    {
        return new Stamp(flow.version(), this.store.versionsFor(flow.workspace()));
    }

    /** The types of steps, with a type for each flow that those of a workspace can use. */
    public List<ModuleDescription> modules(String workspace)
    {
        return this.types(workspace, this.workspaces.shared(workspace)).describe();
    }

    /** @throws InvalidFlow if the text can't be read */
    public Checked read(String workspace, String yaml)
    {
        var shared = this.workspaces.shared(workspace);
        return this.types(workspace, shared).check(FlowDefinition.ofYaml(yaml).within(shared.all()));
    }

    /**
     * Every flow of a workspace can be a step of another, as it was last saved, and those of the default one can be a step of any. Each
     * has the connections of its own workspace.
     */
    private FlowTypes types(String workspace, Shared shared)
    {
        Map<String, FlowDefinition> flows = new LinkedHashMap<>();
        for (var saved : this.store.usableIn(workspace))
        {
            var isIn = saved.workspace().equals(workspace);
            this.parsed.get(new Revision(saved.id(), saved.version()), _ -> parse(saved.yaml())).ifPresent(flow -> flows.put(saved.name().orElseThrow(), titled(saved, flow).within(isIn ? shared.all() : shared.ofAll())));
        }
        return this.types.with(flows);
    }

    /** Its description tells its title, for someone who looks for it by that. */
    private static FlowDefinition titled(SavedFlow saved, FlowDefinition flow)
    {
        if (saved.name().filter(saved.title()::equals).isPresent())
            return flow;
        return new FlowDefinition(Optional.of(saved.title() + flow.description().map(". "::concat).orElse("")), flow.connections(), flow.steps());
    }

    private static Optional<FlowDefinition> parse(String yaml)
    {
        try {
            return Optional.of(FlowDefinition.ofYaml(yaml));
        }
        catch (InvalidFlow _) {
            return Optional.empty();
        }
    }

    /**
     * The nodes that a step makes, of which a slice has several.
     *
     * @throws InvalidFlow if the text can't be read, or if the step can't be made. The others may be wrong
     */
    public Inside inside(String workspace, String yaml, String step)
    {
        var shared = this.workspaces.shared(workspace);
        var flow = FlowDefinition.ofYaml(yaml).within(shared.all());
        var types = this.types(workspace, shared);
        return LibraryFinder.call(() -> this.inside(types, flow, step));
    }

    private Inside inside(FlowTypes types, FlowDefinition flow, String step)
    {
        try (var connections = types.check(flow.alone(step)).connect(this.secrets)) {
            return types.check(flow).inside(step, connections.and());
        }
        catch (RuntimeException e) {
            throw e;
        }
        catch (Exception e) {
            throw new IllegalStateException("The connection of the step " + step + " can't be closed", e);
        }
    }

    /** For a run of it. The caller closes them. */
    public OpenConnections connect(Checked flow)
    {
        return flow.connect(this.secrets);
    }

    /**
     * What the types tell, then what noleme-flow says of the whole, such as streams that can't be joined. That can't be told of a flow
     * that waits for what only a run gives.
     */
    public List<Problem> problems(Checked whole)
    {
        var flow = whole.definition();
        if (flow.steps().isEmpty())
            return List.of(Problem.ofFlow("The flow has no step yet"));
        var problems = new ArrayList<>(whole.problems());
        problems.addAll(this.tooParallel(flow));
        whole.used().forEach((type, used) -> this.tooParallel(used).forEach(problem -> problems.add(Problem.ofFlow(type + ", which it uses, has a problem: " + problem))));
        if (problems.isEmpty())
            problems.addAll(LibraryFinder.call(() -> whole.problemsOfNodes(this.secrets)));
        return List.copyOf(problems);
    }

    private List<Problem> tooParallel(FlowDefinition flow)
    {
        List<Problem> problems = new ArrayList<>();
        flow.steps().forEach((name, step) -> {
            this.tooMuch(step.maxParallelism()).ifPresent(message -> problems.add(Problem.of(name, message)));
            this.tooParallel(name, "inside.", step.inside(), problems);
        });
        return problems;
    }

    /** The changes that a step makes in the flow that it is, and in those that this one uses. */
    private void tooParallel(String step, String path, Map<String, Change> inside, List<Problem> problems)
    {
        inside.forEach((name, change) -> {
            this.tooMuch(change.maxParallelism()).ifPresent(message -> problems.add(new Problem(Optional.of(step), Optional.of(path + name), message)));
            this.tooParallel(step, path + name + ".inside.", change.inside(), problems);
        });
    }

    private Optional<String> tooMuch(Optional<Integer> asked)
    {
        return asked.filter(many -> many > this.properties.maxParallelism()).map(many -> "maxParallelism is " + this.properties.maxParallelism() + " at most here, but got " + many);
    }

    /**
     * @param definition empty if the text can't be read
     * @param problems everything that is wrong, by step. Without any, it can run
     */
    public record CheckedText(Optional<FlowDefinition> definition, List<Problem> problems, List<RunInput> inputs, List<Reachable> connections) {}

    /** @param problems what can't be written. There is no text then */
    public record JavaText(Optional<String> className, Optional<String> text, List<Problem> problems) {}
    /**
     * What a flow is made of: another stamp tells that it was saved since then, or a flow or a connection that it could use.
     *
     * @param usable the versions of the flows and of the workspaces that it has something from, by their ids
     */
    public record Stamp(long version, Map<String, Long> usable) {}
    /** The text of a flow, which never changes. */
    private record Revision(String flow, long version) {}
}
