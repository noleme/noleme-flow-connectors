package com.noleme.flow.playground.api;

import com.noleme.flow.playground.api.access.Access;
import com.noleme.flow.playground.engine.Absent;
import com.noleme.flow.playground.engine.Page;
import com.noleme.flow.playground.engine.access.Forbidden;
import com.noleme.flow.playground.engine.access.Role;
import com.noleme.flow.playground.engine.activation.Activation;
import com.noleme.flow.playground.engine.activation.ActivationStore;
import com.noleme.flow.playground.engine.activation.Scheduler;
import com.noleme.flow.playground.engine.endpoint.Endpoint;
import com.noleme.flow.playground.engine.endpoint.Endpoints;
import com.noleme.flow.playground.engine.flow.FlowStore;
import com.noleme.flow.playground.engine.flow.FlowStore.Trigger;
import com.noleme.flow.playground.engine.flow.Flows;
import com.noleme.flow.playground.engine.flow.SavedFlow;
import com.noleme.flow.playground.engine.flow.SavedFlow.Place;
import com.noleme.flow.playground.engine.flow.SavedFlow.Version;
import com.noleme.flow.playground.engine.measure.Measures;
import com.noleme.flow.playground.engine.measure.Metrics;
import com.noleme.flow.playground.engine.measure.store.MeasureStore;
import com.noleme.flow.playground.engine.schedule.Schedule;
import com.noleme.flow.playground.engine.schedule.Schedules;
import com.noleme.flow.playground.engine.workspace.Workspace;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import org.jboss.resteasy.reactive.RestQuery;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Path("api/flows")
@RunOnVirtualThread
public class FlowResource
{
    private final Flows flows;
    private final Scheduler scheduler;
    private final ActivationStore activations;
    private final Schedules schedules;
    private final Endpoints endpoints;
    private final MeasureStore measures;
    private final Access access;
    private final PageProperties properties;

    public record Summary(String id, Optional<String> name, String title, long version, Instant updatedAt, Optional<Activation> last, Optional<Schedule> schedule, Optional<Endpoint> endpoint) {}
    /**
     * @param name without one, the flow can be changed and run. Its first save gives it one
     * @param title what it is shown as until then
     */
    public record NewFlow(Optional<String> name, Optional<String> title, String yaml) {}
    /**
     * @param version the one that was edited
     * @param name for the first save of a flow that has none
     */
    public record Edited(long version, Optional<String> name, String yaml) {}
    public record Text(String yaml) {}
    record Move(String workspace) {}
    record Rename(String title) {}
    /** @param since the start of the first of the runs that it adds up */
    record Overall(int activations, Optional<Instant> since, Metrics metrics) {}
    /** @param yaml the saved one when absent */
    public record Asked(Optional<String> yaml, Map<String, String> inputs)
    {
        public Asked
        {
            inputs = Objects.requireNonNullElse(inputs, Map.of());
        }
    }

    FlowResource(Flows flows, Scheduler scheduler, ActivationStore activations, Schedules schedules, Endpoints endpoints, MeasureStore measures, Access access, PageProperties properties)
    {
        this.flows = flows;
        this.scheduler = scheduler;
        this.activations = activations;
        this.schedules = schedules;
        this.endpoints = endpoints;
        this.measures = measures;
        this.access = access;
        this.properties = properties;
    }

    /** @param name a part of its title or of its name */
    @GET
    public Answer<Page<Summary>> some(
        @RestQuery @DefaultValue(Workspace.DEFAULT) String workspace,
        @RestQuery Optional<String> name,
        @RestQuery Optional<Trigger> trigger,
        @RestQuery @DefaultValue("NAME") FlowStore.Sort sort,
        @RestQuery @DefaultValue("ASC") Page.Order order,
        @RestQuery @DefaultValue("1") int page,
        @RestQuery @DefaultValue("25") int size
    )
    {
        this.access.check(Role.VIEWER, workspace);
        var last = this.activations.lastOfEachFlow().stream().collect(Collectors.toMap(Activation::flow, Function.identity()));
        var schedules = this.schedules.all().stream().collect(Collectors.toMap(Schedule::flow, Function.identity()));
        var endpoints = this.endpoints.all().stream().collect(Collectors.toMap(Endpoint::flow, Function.identity()));
        var flows = this.flows.in(workspace, new FlowStore.Filter(name, trigger), sort, order, new Page.Wanted(page, size));
        return Answer.of(new Page<>(flows.items().stream()
            .map(flow -> new Summary(flow.id(), flow.name(), flow.title(), flow.version(), flow.updatedAt(), Optional.ofNullable(last.get(flow.id())), Optional.ofNullable(schedules.get(flow.id())), Optional.ofNullable(endpoints.get(flow.id()))))
            .toList(), flows.total()
        ));
    }

    @POST
    public Answer<SavedFlow> create(@RestQuery @DefaultValue(Workspace.DEFAULT) String workspace, NewFlow flow)
    {
        this.access.check(Role.ADMIN, workspace);
        return Answer.of(flow.name()
            .map(name -> this.flows.create(workspace, name, flow.yaml()))
            .orElseGet(() -> this.flows.open(workspace, flow.title().orElse(null), flow.yaml()))
        );
    }

    @GET
    @Path("{id}")
    public Answer<SavedFlow> one(String id)
    {
        return Answer.of(this.access.flow(Role.VIEWER, id));
    }

    /** The one that others use as {@code flows.NAME}. */
    @GET
    @Path("named/{name}")
    public Answer<SavedFlow> named(String name)
    {
        var flow = this.flows.named(name).orElseThrow(Absent::new);
        this.access.check(Role.VIEWER, flow.workspace());
        return Answer.of(flow);
    }

    @GET
    @Path("{id}/versions")
    public Answer<List<Version>> versions(String id)
    {
        return Answer.of(this.flows.versions(this.access.flow(Role.VIEWER, id).id()));
    }

    @GET
    @Path("{id}/versions/{version}")
    public Answer<Text> version(String id, long version)
    {
        this.access.flow(Role.VIEWER, id);
        return Answer.of(new Text(this.flows.text(id, version).orElseThrow(Absent::new)));
    }

    @PUT
    @Path("{id}")
    public Answer<SavedFlow> save(String id, Edited edited)
    {
        this.access.flow(Role.ADMIN, id);
        var saved = edited.name()
            .map(name -> this.flows.name(id, name, edited.yaml()))
            .orElseGet(() -> this.flows.save(id, edited.version(), edited.yaml()))
            .orElseThrow(Absent::new);
        this.schedules.saved(saved);
        return Answer.of(saved);
    }

    @PUT
    @Path("{id}/layout")
    public void arrange(String id, Map<String, Place> layout)
    {
        this.access.flow(Role.ADMIN, id);
        if (!this.flows.arrange(id, layout))
            throw new Absent();
    }

    /** Its name stays: other flows use it by that. */
    @PUT
    @Path("{id}/title")
    public void rename(String id, Rename rename)
    {
        this.access.flow(Role.ADMIN, id);
        if (!this.flows.rename(id, rename.title()))
            throw new Absent();
    }

    @PUT
    @Path("{id}/workspace")
    public void move(String id, Move move)
    {
        this.access.flow(Role.ADMIN, id);
        this.access.check(Role.ADMIN, move.workspace());
        if (!this.flows.move(id, move.workspace()))
            throw new Absent();
    }

    @DELETE
    @Path("{id}")
    public void delete(String id)
    {
        this.access.flow(Role.ADMIN, id);
        if (!this.flows.delete(id))
            throw new Absent();
        this.endpoints.forget(id);
    }

    /** Of its latest runs together, whatever their text was. */
    @GET
    @Path("{id}/metrics")
    public Answer<Overall> metrics(String id)
    {
        var latest = this.measures.latest(this.access.flow(Role.VIEWER, id).id(), this.properties.metricsSumMaxSize());
        var since = latest.isEmpty() ? Optional.<Instant>empty() : Optional.of(latest.getLast().at());
        return Answer.of(new Overall(latest.size(), since, Metrics.sum(latest.stream().map(Measures::metrics).toList())));
    }

    /**
     * Runs the text that is given, which may not be saved yet.
     *
     * @throws Forbidden for an operator, if it isn't the saved one: whoever writes a text can have it do anything
     */
    @POST
    @Path("{id}/activations")
    public Answer<Activation> run(String id, Asked asked)
    {
        var flow = this.access.flow(Role.OPERATOR, id);
        var yaml = asked.yaml().orElse(flow.yaml());
        if (!flow.yaml().equals(yaml) && this.access.grants().roleIn(flow.workspace()).filter(Role.ADMIN::equals).isEmpty())
            throw new Forbidden("Only the last saved version can be run by an operator. Load the flow again if someone saved another one");
        return Answer.of(this.scheduler.ask(flow, yaml, asked.inputs()));
    }

    /** How many of its runs can still be stopped. */
    @GET
    @Path("{id}/going")
    public Answer<Long> going(String id)
    {
        return Answer.of(this.activations.active(this.access.flow(Role.VIEWER, id).id()).stream().filter(one -> one.stopAskedAt().isEmpty()).count());
    }

    /** Asks for it, for all its runs that aren't over. */
    @POST
    @Path("{id}/stop")
    public void stopAll(String id)
    {
        this.scheduler.askToStopAll(this.access.flow(Role.OPERATOR, id).id());
    }
}
