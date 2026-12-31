package com.noleme.flow.playground.api;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.run.Pace;
import com.noleme.flow.playground.api.access.Access;
import com.noleme.flow.playground.engine.Absent;
import com.noleme.flow.playground.engine.Conflict;
import com.noleme.flow.playground.engine.Page;
import com.noleme.flow.playground.engine.access.Role;
import com.noleme.flow.playground.engine.activation.Activation;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.activation.ActivationStore;
import com.noleme.flow.playground.engine.activation.ActivationStore.Filter;
import com.noleme.flow.playground.engine.activation.ActivationStore.Sort;
import com.noleme.flow.playground.engine.activation.Scheduler;
import com.noleme.flow.playground.engine.activation.outcome.Outcome;
import com.noleme.flow.playground.engine.measure.Measures;
import com.noleme.flow.playground.engine.measure.Measures.Progress;
import com.noleme.flow.playground.engine.workspace.Workspace;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.sse.Sse;
import jakarta.ws.rs.sse.SseEventSink;
import org.jboss.resteasy.reactive.RestQuery;

import java.time.Duration;
import java.util.Optional;

@Path("api/activations")
@RunOnVirtualThread
public class ActivationResource
{
    private final Scheduler scheduler;
    private final ActivationStore store;
    private final Access access;
    private final PageProperties properties;

    ActivationResource(Scheduler scheduler, ActivationStore store, Access access, PageProperties properties)
    {
        this.scheduler = scheduler;
        this.store = store;
        this.access = access;
        this.properties = properties;
    }

    /**
     * Of a flow, or of all those of a workspace. The latest first, unless told otherwise.
     *
     * @param within how many seconds ago it was asked for, at most
     * @param lasted for how many seconds it ran, at least
     */
    @GET
    public Answer<Page<Activation>> some(
        @RestQuery Optional<String> flow,
        @RestQuery @DefaultValue(Workspace.DEFAULT) String workspace,
        @RestQuery Optional<State> state,
        @RestQuery Optional<Long> within,
        @RestQuery Optional<Long> lasted,
        @RestQuery @DefaultValue("STARTED") Sort sort,
        @RestQuery @DefaultValue("DESC") Page.Order order,
        @RestQuery @DefaultValue("1") int page,
        @RestQuery @DefaultValue("25") int size
    ) {
        var isOfOne = flow.isPresent();
        flow.ifPresentOrElse(one -> this.access.flow(Role.VIEWER, one), () -> this.access.check(Role.VIEWER, workspace));
        return Answer.of(this.store.some(
            new Filter(Optional.of(workspace).filter(_ -> !isOfOne), flow, state, within.map(Duration::ofSeconds), lasted.map(Duration::ofSeconds)),
            sort, order,
            new Page.Wanted(page, size)
        ));
    }

    @GET
    @Path("{id}")
    public Answer<Activation.Detail> one(String id)
    {
        this.find(Role.VIEWER, id);
        var run = this.store.detail(id).orElseThrow(Absent::new);
        return Answer.of(new Activation.Detail(run.activation(), run.yaml(), run.outcome().or(() -> this.scheduler.outcome(id).map(Formats.JSON::valueToTree))));
    }

    /** Up to now, for one that runs. Empty if nothing is kept of it. */
    @GET
    @Path("{id}/measures")
    public Answer<Optional<Measures>> measures(String id)
    {
        return Answer.of(this.scheduler.measures(this.find(Role.VIEWER, id).id()));
    }

    /**
     * Asks for it: the activation tells when it is over. Nothing happens to one that is over already.
     *
     * @param now to cut a run that never ends, which would otherwise finish what it took
     */
    @POST
    @Path("{id}/stop")
    public Answer<Activation> stop(String id, @QueryParam("now") boolean now)
    {
        var activation = this.find(Role.OPERATOR, id).id();
        if (now)
            this.scheduler.cut(activation);
        else
            this.scheduler.askToStop(activation);
        return Answer.of(this.store.find(id).orElseThrow(Absent::new));
    }

    /** Holds a stream back, lets it go on, or ends it with what it gave. */
    @PUT
    @Path("{id}/pace")
    public Answer<Activation> pace(String id, Paced paced)
    {
        var activation = this.find(Role.OPERATOR, id);
        if (paced.step() == null || paced.pace() == null || !this.scheduler.pace(id, paced.step(), paced.pace()))
            throw new Conflict("This run has no stream " + paced.step() + " that can be held back, or isn't running");
        return Answer.of(activation);
    }

    /**
     * What it tells, from the start, or from what the browser has: it sends the id of the last event when it comes back.
     * A {@code progress} comes when there is some, with all of it, and so does an {@code outcome}, up to now. A {@code state} comes at each change, and nothing comes after the one
     * that ends it.
     * <p>
     * shortcut: each page that follows a run reads the database five times a second, until that is too much for it.
     */
    @GET
    @Path("{id}/news")
    @Produces(MediaType.SERVER_SENT_EVENTS)
    public void news(String id, @HeaderParam("Last-Event-ID") @DefaultValue("0") long last, @Context SseEventSink sink, @Context Sse sse) throws Exception
    {
        /* Before the sink is there to close: closing it answers that all is well */
        this.find(Role.VIEWER, id);
        Optional<Activation> told = Optional.empty();
        var toldOf = Progress.NONE;
        var shown = Outcome.NONE;
        /* It can be large */
        long looksForAnOutcome = Math.max(1, this.properties.resultRefresh().dividedBy(this.properties.runRefresh()));
        try (sink) {
            for (long looks = 0; !sink.isClosed(); looks++)
            {
                /* Read before the news: all of them are there when it says that it is over */
                var activation = this.store.find(id).orElseThrow(Absent::new);
                for (var news : this.store.newsAfter(id, last))
                {
                    sink.send(sse.newEventBuilder().id(String.valueOf(news.seq())).name("news").data(news.content()).build()).toCompletableFuture().get();
                    last = news.seq();
                }
                var progress = this.scheduler.progress(id);
                if (!progress.equals(toldOf))
                {
                    sink.send(sse.newEventBuilder().name("progress").mediaType(MediaType.APPLICATION_JSON_TYPE).data(progress).build()).toCompletableFuture().get();
                    toldOf = progress;
                }
                var outcome = looks % looksForAnOutcome == 0 ? this.scheduler.outcome(id).orElse(shown) : shown;
                if (!outcome.equals(shown))
                {
                    sink.send(sse.newEventBuilder().name("outcome").mediaType(MediaType.APPLICATION_JSON_TYPE).data(outcome).build()).toCompletableFuture().get();
                    shown = outcome;
                }
                if (!told.equals(Optional.of(activation)))
                {
                    sink.send(sse.newEventBuilder().name("state").mediaType(MediaType.APPLICATION_JSON_TYPE).data(activation).build()).toCompletableFuture().get();
                    told = Optional.of(activation);
                }
                if (activation.state().isOver())
                    return;
                Thread.sleep(this.properties.runRefresh());
            }
        }
    }

    /** What someone may do with a run is what they may do with its flow. */
    private Activation find(Role role, String id)
    {
        var activation = this.store.find(id).orElseThrow(Absent::new);
        this.access.flow(role, activation.flow());
        return activation;
    }

    /** @param step as in {@code orders/split} for one of a flow that is a step */
    public record Paced(String step, Pace pace) {}
}
