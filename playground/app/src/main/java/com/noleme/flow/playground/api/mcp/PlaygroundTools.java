package com.noleme.flow.playground.api.mcp;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.description.ConnectionDescription;
import com.noleme.flow.connect.module.description.ModuleDescription;
import com.noleme.flow.connect.module.description.TypeDescription;
import com.noleme.flow.connect.module.description.VariableDescription;
import com.noleme.flow.connect.module.description.WrapperDescription;
import com.noleme.flow.connect.module.run.Pace;
import com.noleme.flow.playground.api.ActivationResource;
import com.noleme.flow.playground.api.BlueprintResource;
import com.noleme.flow.playground.api.EndpointResource;
import com.noleme.flow.playground.api.FlowResource;
import com.noleme.flow.playground.api.ModuleResource;
import com.noleme.flow.playground.api.ScheduleResource;
import com.noleme.flow.playground.api.WorkspaceResource;
import com.noleme.flow.playground.engine.Absent;
import com.noleme.flow.playground.engine.Conflict;
import com.noleme.flow.playground.engine.InvalidName;
import com.noleme.flow.playground.engine.Page;
import com.noleme.flow.playground.engine.access.Forbidden;
import com.noleme.flow.playground.engine.activation.Activation;
import com.noleme.flow.playground.engine.activation.ActivationStore;
import com.noleme.flow.playground.engine.activation.RefusedActivation;
import com.noleme.flow.playground.engine.activation.outcome.Values;
import com.noleme.flow.playground.engine.endpoint.Endpoint.Format;
import com.noleme.flow.playground.engine.endpoint.Endpoint.Verb;
import com.noleme.flow.playground.engine.flow.FlowStore;
import com.noleme.flow.playground.engine.flow.FlowStore.Trigger;
import com.noleme.flow.playground.engine.flow.Flows;
import com.noleme.flow.playground.engine.flow.SavedFlow;
import com.noleme.flow.playground.engine.flow.SavedFlow.Version;
import com.noleme.flow.playground.engine.look.Look;
import com.noleme.flow.playground.engine.schedule.When;
import com.noleme.flow.playground.engine.workspace.Reachable;
import com.noleme.flow.playground.engine.workspace.Workspace;
import com.noleme.flow.playground.sample.Blueprint;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.Tool.Annotations;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.WrapBusinessError;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.exc.ValueInstantiationException;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * What the page can do, as tools for an agent: each one calls what answers the page, so both are told the same. None deletes a flow, a run or a workspace. Those that only read say
 * so: ChatGuard lets them through.
 */
@WrapBusinessError({Absent.class, Conflict.class, Forbidden.class, InvalidFlow.class, InvalidName.class, RefusedActivation.class})
public final class PlaygroundTools
{
    private final ActivationResource activations;
    private final FlowResource flows;
    private final ModuleResource modules;
    private final BlueprintResource blueprints;
    private final WorkspaceResource workspaces;
    private final ScheduleResource schedules;
    private final EndpointResource endpoints;
    private final Look look;
    private final int largestValue;

    private static final String WORKSPACE = "the id of a workspace";
    private static final String FLOW = "the id of a flow, as flows tells it";
    private static final String PAGE = "from 1. The answer tells how many there are in total";
    private static final String SIZE = "how many on a page, " + Page.Wanted.LARGEST + " at most";
    private static final String ACTIVATION = "the id of a run, as run tells it";
    private static final String YAML = "the whole text of the flow";
    private static final String WHEN = "one of { kind: every, many: 15, unit: MINUTES }, with SECONDS, MINUTES, HOURS, DAYS or WEEKS, counted from when it's set; { kind: cron, expression: \"0 2 * * *\", zone: Europe/Paris }, the five fields of a crontab on the clock of that zone, or of the server without zone; { kind: always }, one run that starts again whenever it ends, for a flow that reads a stream without end";
    private static final String TURN_INPUTS = "the inputs of each run by key, as texts. ${today} and ${yesterday} are the day of the turn and the one before, such as 2026-12-27, and the variables can be used too, except run.uid and run.started-at: the run hasn't started yet. Those that have a default can be left out";
    private static final String CONNECTIONS = "the whole text: connections:, and under it each one by its name, with its type, such as s3, and its config. What config takes is in the module of that type. For a password or a key, only the name of a secret, as in { secret: SHOP_PASSWORD }, and never its value: whoever runs the application sets it";

    PlaygroundTools(ActivationResource activations, FlowResource flows, ModuleResource modules, BlueprintResource blueprints, WorkspaceResource workspaces, ScheduleResource schedules, EndpointResource endpoints, Look look, @ConfigProperty(name = "playground.mcp.max-value-bytes") int largestValue)
    {
        this.activations = activations;
        this.flows = flows;
        this.modules = modules;
        this.blueprints = blueprints;
        this.workspaces = workspaces;
        this.schedules = schedules;
        this.endpoints = endpoints;
        this.look = look;
        this.largestValue = largestValue;
    }

    @Tool(description = "The workspaces. Each has its flows, and its text has the connections that they share. Those of the default one are for all", annotations = @Annotations(readOnlyHint = true))
    public List<Workspace> workspaces()
    {
        return this.workspaces.all().payload();
    }

    @Tool(description = "The connections that the flows of a workspace can use, with what is wrong with each: those of the flow aren't there. Scope tells whose they are: WORKSPACE its own, EVERYWHERE those of the default workspace, for all, PROVISIONED those of the application's configuration, for all too, which can't be changed here. With a text, what they would be once it's saved: check before saving", annotations = @Annotations(readOnlyHint = true))
    public List<Reachable> connections(
        @ToolArg(description = WORKSPACE, defaultValue = Workspace.DEFAULT) String workspace,
        @ToolArg(description = CONNECTIONS + ". The saved one when absent", required = false) String yaml
    ) {
        var text = yaml == null ? this.workspaces.one(workspace).payload().yaml() : yaml;
        return this.workspaces.check(workspace, new WorkspaceResource.Text(text)).payload();
    }

    @Tool(description = "Saves the connections that the flows of a workspace share, and tells what is wrong with each. In the default workspace, they are for the flows of all. One that a single flow uses belongs in the text of that flow instead. Once there are two of a type, a step that doesn't name its connection is refused: when this adds a second one, name the first one in the flows that use it, before saving this. It's refused if someone saved others meanwhile: read the workspace again, and make the change in that text")
    public List<Reachable> saveConnections(
        @ToolArg(description = WORKSPACE + ". default for all of them") String workspace,
        @ToolArg(description = "the version of the workspace that was changed, as workspaces tells it") long version,
        @ToolArg(description = CONNECTIONS + ". Keep the others, and the comments") String yaml
    ) {
        var before = this.workspaces.one(workspace).payload();
        var saved = this.workspaces.save(workspace, new WorkspaceResource.Edited(version, before.name(), before.description(), Optional.of(before.badge()), yaml)).payload();
        return this.connections(workspace, saved.yaml());
    }

    @Tool(description = "The modules, with the names of their steps, and of the wrappers that any step can be called through. The module tool tells the rest", annotations = @Annotations(readOnlyHint = true))
    public List<About> modules(@ToolArg(description = WORKSPACE, defaultValue = Workspace.DEFAULT) String workspace)
    {
        return this.modules.modules(workspace).payload().stream()
            .map(module -> new About(
                module.name(),
                module.description(),
                module.connection().map(ConnectionDescription::type),
                module.types().stream().map(TypeDescription::type).toList(),
                module.wrappers().stream().map(WrapperDescription::wrapper).toList()
            ))
            .toList()
        ;
    }

    @Tool(description = "All about a module: what each of its steps takes and gives, its settings and those of its connection, as JSON schemas. Read it before using a step", annotations = @Annotations(readOnlyHint = true))
    public ModuleDescription module(
        @ToolArg(description = "its name, such as s3") String name,
        @ToolArg(description = WORKSPACE, defaultValue = Workspace.DEFAULT) String workspace
    ) {
        return this.modules.modules(workspace).payload().stream().filter(module -> module.name().equals(name)).findFirst().orElseThrow(Absent::new);
    }

    @Tool(description = "The variables: values that any setting can use without asking the run for them, as in ${now.date} or ${flow.name}. Use one rather than an input for what the run knows by itself", annotations = @Annotations(readOnlyHint = true))
    public List<VariableDescription> variables()
    {
        return this.modules.variables().payload();
    }

    @Tool(description = "Flows that do what many need, such as files into a database. Each runs as it is: good examples of the format, and to start one from", annotations = @Annotations(readOnlyHint = true))
    public List<Blueprint> blueprints()
    {
        return this.blueprints.all().payload();
    }

    @Tool(description = "What is at an address of the web, before writing a flow that reads it: its size, its encoding, the files of a zip, and how it starts, as it is. Of JSON, the first items of each list. For more, such as how many rows have a value, run a flow that reads it", annotations = @Annotations(readOnlyHint = true, openWorldHint = true))
    public Look.Seen look(@ToolArg(description = "such as https://example.com/data.csv") String address) throws InterruptedException
    {
        try {
            return this.look.at(URI.create(address));
        }
        catch (IOException | IllegalArgumentException e) {
            throw new ToolCallException("It can't be read: " + Objects.requireNonNullElse(e.getMessage(), e.getClass().getSimpleName()));
        }
    }

    @Tool(description = "The flows of a workspace, each with its last run, its schedule and its API", annotations = @Annotations(readOnlyHint = true))
    public Page<FlowResource.Summary> flows(
        @ToolArg(description = WORKSPACE, defaultValue = Workspace.DEFAULT) String workspace,
        @ToolArg(description = "only those that a SCHEDULE runs, those that are an API, those with a schedule or an API that is PAUSED, or those with NONE of them. All flows when absent", required = false) Trigger trigger,
        @ToolArg(description = PAGE, defaultValue = "1") int page,
        @ToolArg(description = SIZE, defaultValue = "25") int size
    ) {
        return this.flows.some(workspace, Optional.empty(), Optional.ofNullable(trigger), FlowStore.Sort.NAME, Page.Order.ASC, page, size).payload();
    }

    @Tool(description = "A flow, with its text and its version, which saveFlow needs", annotations = @Annotations(readOnlyHint = true))
    public SavedFlow flow(@ToolArg(description = FLOW) String id)
    {
        return this.flows.one(id).payload();
    }

    @Tool(description = "What is wrong with a text, by step and setting, the inputs that a run of it takes, and the connections that it can use. Nothing is saved. Check before saving or running", annotations = @Annotations(readOnlyHint = true))
    public Flows.CheckedText checkFlow(
        @ToolArg(description = YAML) String yaml,
        @ToolArg(description = WORKSPACE, defaultValue = Workspace.DEFAULT) String workspace
    ) {
        return this.modules.check(workspace, new ModuleResource.Text(yaml)).payload();
    }

    @Tool(description = "Makes a flow. Its name is the only one, in all workspaces")
    public SavedFlow createFlow(
        @ToolArg(description = "letters, digits, spaces, dots, - and _") String name,
        @ToolArg(description = YAML) String yaml,
        @ToolArg(description = WORKSPACE, defaultValue = Workspace.DEFAULT) String workspace
    ) {
        return this.flows.create(workspace, new FlowResource.NewFlow(Optional.of(name), Optional.empty(), yaml)).payload();
    }

    @Tool(description = "Saves a new version of a flow. One that is always active starts again with it. It's refused if someone saved another one meanwhile: read the flow again, and make the change in that text")
    public SavedFlow saveFlow(
        @ToolArg(description = FLOW) String id,
        @ToolArg(description = "the one that was changed") long version,
        @ToolArg(description = YAML + ". Keep the comments, and what isn't part of the change") String yaml,
        @ToolArg(description = "only for one that has no name yet, whose version is 0: letters, digits, spaces, dots, - and _", required = false) String name
    ) {
        return this.flows.save(id, new FlowResource.Edited(version, Optional.ofNullable(name), yaml)).payload();
    }

    @Tool(description = "The versions of a flow, to compare them or go back to one: saving its text makes a new version", annotations = @Annotations(readOnlyHint = true))
    public List<Version> versions(@ToolArg(description = FLOW) String id)
    {
        return this.flows.versions(id).payload();
    }

    @Tool(description = "The text that a flow had in a version", annotations = @Annotations(readOnlyHint = true))
    public String versionText(@ToolArg(description = FLOW) String id, long version)
    {
        return this.flows.version(id, version).payload().yaml();
    }

    @Tool(description = "Runs a flow for real: it reads and writes what its connections lead to. Answers at once: ask activation for the outcome")
    public Activation run(
        @ToolArg(description = FLOW) String id,
        @ToolArg(description = "a text to run without saving it. The saved one when absent", required = false) String yaml,
        @ToolArg(description = "the inputs by key, as texts: a list is one in JSON, or has an item per line. Those that have a default can be left out", required = false) Map<String, String> inputs
    ) {
        return this.flows.run(id, new FlowResource.Asked(Optional.ofNullable(yaml), inputs)).payload();
    }

    @Tool(description = "The latest runs of a flow, or of a workspace, the last one first", annotations = @Annotations(readOnlyHint = true))
    public Page<Activation> activations(
        @ToolArg(description = FLOW + ". All those of the workspace when absent", required = false) String flow,
        @ToolArg(description = WORKSPACE, defaultValue = Workspace.DEFAULT) String workspace,
        @ToolArg(description = PAGE, defaultValue = "1") int page,
        @ToolArg(description = SIZE, defaultValue = "25") int size
    ) {
        return this.activations.some(Optional.ofNullable(flow), workspace, Optional.empty(), Optional.empty(), Optional.empty(), ActivationStore.Sort.STARTED, Page.Order.DESC, page, size).payload();
    }

    @Tool(description = "A run: its state, the text that ran, what flow.sample saw, up to now while it runs, and, once it's over, what went wrong, and what flow.collect and flow.collect-all kept. Of a large value, only the start comes, and a chart comes without its rows: keep the table for them", annotations = @Annotations(readOnlyHint = true))
    public Activation.Detail activation(@ToolArg(description = ACTIVATION) String id)
    {
        var run = this.activations.one(id).payload();
        return new Activation.Detail(run.activation(), run.yaml(), run.outcome().map(this::shortened));
    }

    /** What a page shows would fill what an agent reads. */
    private JsonNode shortened(JsonNode outcome)
    {
        for (var kind : List.of("results", "samples", "failures"))
            for (var kept : outcome.path(kind))
            {
                if (kept.path("charts").asBoolean(false))
                    kept.path("value").findParents("shown").forEach(rows -> ((ObjectNode) rows).remove("shown"));
                var part = Values.cut(kept.path("value"), this.largestValue);
                if (part != kept.path("value"))
                    ((ObjectNode) kept).put("cut", true).set("value", part);
            }
        return outcome;
    }

    @Tool(description = "When a flow runs by itself: its schedule, and the next times that it starts. null if it has none, and only runs when someone asks", annotations = @Annotations(readOnlyHint = true))
    public Optional<ScheduleResource.Told> schedule(@ToolArg(description = FLOW) String id)
    {
        return this.schedules.one(id).payload();
    }

    @Tool(description = "What a schedule would be, with the next times that the flow would start: setSchedule without setting anything. Check before setting", annotations = @Annotations(readOnlyHint = true))
    public ScheduleResource.Told checkSchedule(
        @ToolArg(description = FLOW) String id,
        @ToolArg(description = WHEN) Map<String, Object> when,
        @ToolArg(description = TURN_INPUTS, required = false) Map<String, String> inputs
    ) {
        return this.schedules.check(id, new ScheduleResource.Wanted(when(when), Objects.requireNonNullElse(inputs, Map.of()), true)).payload();
    }

    @Tool(description = "Makes a flow run by itself, in place of the schedule that it has, if any. Each run is for real, of the last saved version. A turn is skipped while the flow still runs. A flow that is always active can't be run by hand")
    public ScheduleResource.Told setSchedule(
        @ToolArg(description = FLOW) String id,
        @ToolArg(description = WHEN) Map<String, Object> when,
        @ToolArg(description = TURN_INPUTS, required = false) Map<String, String> inputs,
        @ToolArg(description = "false to set it paused", defaultValue = "true") boolean isOn
    ) {
        return this.schedules.set(id, new ScheduleResource.Wanted(when(when), Objects.requireNonNullElse(inputs, Map.of()), isOn)).payload();
    }

    @Tool(description = "Pauses the schedule of a flow, which keeps its times and its inputs. A run that has begun goes on, unless the flow is always active")
    public ScheduleResource.Told pauseSchedule(@ToolArg(description = FLOW) String id)
    {
        return this.turn(id, false);
    }

    @Tool(description = "Takes the schedule of a flow up again after a pause, with the same times and inputs. The turns of the pause aren't made up for")
    public ScheduleResource.Told resumeSchedule(@ToolArg(description = FLOW) String id)
    {
        return this.turn(id, true);
    }

    @Tool(description = "Removes the schedule of a flow, which only runs when someone asks from then on. Gives what it was, for setSchedule to put it back. To hold it for a while, pause it instead")
    public ScheduleResource.Told removeSchedule(@ToolArg(description = FLOW) String id)
    {
        var former = this.scheduleOf(id);
        this.schedules.remove(id);
        return former;
    }

    private ScheduleResource.Told turn(String id, boolean isOn)
    {
        var schedule = this.scheduleOf(id).schedule();
        return this.schedules.set(id, new ScheduleResource.Wanted(schedule.when(), schedule.inputs(), isOn)).payload();
    }

    private ScheduleResource.Told scheduleOf(String id)
    {
        return this.schedule(id).orElseThrow(() -> new Conflict("This flow has no schedule: set one first"));
    }

    /** As an argument of its own type, what is wrong with it wouldn't be told. */
    private static When when(Map<String, Object> given)
    {
        try {
            return Formats.JSON.convertValue(given, When.class);
        }
        catch (ValueInstantiationException e) {
            throw new ToolCallException(e.getCause().getMessage());
        }
        catch (JacksonException e) {
            throw new ToolCallException("when can't be read: " + e.getOriginalMessage());
        }
    }

    @Tool(description = "How programs call a flow: its API, with its verb and its path, the result that answers and the inputs that a call can give. problems tells why it can't be called as it was last saved. null if it has none", annotations = @Annotations(readOnlyHint = true))
    public Optional<EndpointResource.Told> api(@ToolArg(description = FLOW) String id)
    {
        return this.endpoints.one(id).payload();
    }

    @Tool(description = "Makes a flow an API, in place of the one that it has, if any. A program then calls it on its path, with its inputs as an object in JSON, or in the query of the address for DELETE, and an API key in the header X-API-Key if there is a login. Each call runs the last saved version for real, and is answered with one of its results. A flow with a stream that never ends can't be one")
    public EndpointResource.Told setApi(
        @ToolArg(description = FLOW) String id,
        @ToolArg(description = "the HTTP verb that it's called with", defaultValue = "POST") Verb verb,
        @ToolArg(description = "the name of the result that is sent back, as flow.collect names it") String result,
        @ToolArg(description = "JSON for application/json, or TEXT for text/plain", defaultValue = "JSON") Format format,
        @ToolArg(description = "the keys of the inputs that a call can give. None when absent", required = false) Set<String> asked,
        @ToolArg(description = "the values of the other inputs by key, as texts, and of those that a call may leave out. Those that have a default can be left out", required = false) Map<String, String> inputs,
        @ToolArg(description = "how long an answer is sent again to the calls that give the same inputs, without running the flow: from 1 to 86400 seconds. Each call runs it when absent", required = false) Integer cacheSeconds,
        @ToolArg(description = "false to set it paused: calls are refused then", defaultValue = "true") boolean isOn
    ) {
        return this.endpoints.set(id, new EndpointResource.Wanted(verb, result, format, asked, inputs, cacheSeconds, isOn)).payload();
    }

    @Tool(description = "Removes the API of a flow, whose calls are refused from then on. Gives what it was, for setApi to put it back")
    public EndpointResource.Told removeApi(@ToolArg(description = FLOW) String id)
    {
        var former = this.api(id).orElseThrow(() -> new Conflict("This flow has no API"));
        this.endpoints.remove(id);
        return former;
    }

    @Tool(description = "Asks a run to stop. The activation tool tells when it has. One that never ends, such as one that reads a topic, completes what it took and succeeds. Any other is cut. Stopping the run of a flow that is always active pauses its schedule")
    public Activation stop(@ToolArg(description = ACTIVATION) String id, @ToolArg(description = "true to cut one that never ends too, such as one that takes too long to complete what it took. The next run may do that again", defaultValue = "false") boolean now)
    {
        return this.activations.stop(id, now).payload();
    }

    @Tool(description = "Asks all the runs of a flow to stop, those that wait too. Gives its latest runs")
    public Page<Activation> stopAll(@ToolArg(description = FLOW) String flow)
    {
        this.flows.stopAll(flow);
        return this.activations.some(Optional.of(flow), Workspace.DEFAULT, Optional.empty(), Optional.empty(), Optional.empty(), ActivationStore.Sort.STARTED, Page.Order.DESC, 1, Page.Wanted.LARGEST).payload();
    }

    @Tool(description = "Holds one stream of a run back (WAIT), lets it go on (GO_ON), or ends it early (STOP): what it gave still goes through, and the run ends well")
    public Activation pace(@ToolArg(description = ACTIVATION) String id, @ToolArg(description = "the step that streams. few/orders for the step orders of the flow that the step few is") String step, Pace pace)
    {
        return this.activations.pace(id, new ActivationResource.Paced(step, pace)).payload();
    }

    /** A module without the settings of its steps, which are long. */
    public record About(String name, String description, Optional<String> connection, List<String> steps, List<String> wrappers) {}
}
