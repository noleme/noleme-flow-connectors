package com.noleme.flow.playground.api;

import com.noleme.flow.playground.api.access.Access;
import com.noleme.flow.playground.engine.access.Role;
import com.noleme.flow.playground.engine.schedule.Schedule;
import com.noleme.flow.playground.engine.schedule.Schedules;
import com.noleme.flow.playground.engine.schedule.When;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;
import tools.jackson.databind.exc.ValueInstantiationException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * When a flow runs by itself.
 */
@Path("api/flows/{id}/schedule")
@RunOnVirtualThread
public class ScheduleResource
{
    private final Schedules schedules;
    private final Access access;

    private static final int NEXT_TURNS = 3;

    public record Wanted(When when, Map<String, String> inputs, boolean isOn)
    {
        public Wanted
        {
            inputs = Objects.requireNonNullElse(inputs, Map.of());
        }

        /** @throws InvalidBody if it is missing */
        @Override
        public When when()
        {
            return Optional.ofNullable(this.when).orElseThrow(() -> new InvalidBody("when is missing: it says when the flow runs"));
        }
    }

    /** @param next the times that it starts, as far as anyone can tell */
    public record Told(Schedule schedule, List<Instant> next) {}

    ScheduleResource(Schedules schedules, Access access)
    {
        this.schedules = schedules;
        this.access = access;
    }

    /** Empty if it has none. */
    @GET
    public Answer<Optional<Told>> one(String id)
    {
        return Answer.of(this.schedules.find(this.access.flow(Role.VIEWER, id).id()).map(this::told));
    }

    @PUT
    public Answer<Told> set(String id, Wanted wanted)
    {
        return Answer.of(this.told(this.schedules.set(this.access.flow(Role.OPERATOR, id), wanted.when(), wanted.inputs(), wanted.isOn())));
    }

    /** What it would be. */
    @POST
    @Path("check")
    public Answer<Told> check(String id, Wanted wanted)
    {
        return Answer.of(this.told(this.schedules.check(this.access.flow(Role.VIEWER, id), wanted.when(), wanted.inputs(), wanted.isOn())));
    }

    @DELETE
    public void remove(String id)
    {
        this.schedules.remove(this.access.flow(Role.OPERATOR, id).id());
    }

    /** A time that can't be tells why. Here only: for all of them, it would answer the addresses of the page, which aren't found. */
    @ServerExceptionMapper
    Response unreadable(WebApplicationException e)
    {
        return e.getCause() instanceof ValueInstantiationException wrong && wrong.getCause() instanceof IllegalArgumentException cause
            ? Errors.error(400, cause.getMessage(), Map.of())
            : e.getResponse();
    }

    private Told told(Schedule schedule)
    {
        return new Told(schedule, this.schedules.next(schedule, NEXT_TURNS));
    }
}
