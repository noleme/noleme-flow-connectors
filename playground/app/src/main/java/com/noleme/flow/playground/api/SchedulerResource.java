package com.noleme.flow.playground.api;

import com.noleme.flow.playground.api.access.Access;
import com.noleme.flow.playground.engine.activation.RunLimits;
import com.noleme.flow.playground.engine.activation.Scheduler;
import com.noleme.flow.playground.engine.activation.Scheduler.Places;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;

/** How many runs go on at once, in all workspaces. Only the admins of the application decide of it. */
@Path("api/scheduler")
@RunOnVirtualThread
public class SchedulerResource
{
    private final Scheduler scheduler;
    private final Access access;

    /**
     * @param manual those that someone starts
     * @param scheduled those of the schedules
     */
    public record Told(Places manual, Places scheduled) {}

    public record Wanted(int manual, int scheduled)
    {
        private RunLimits limits()
        {
            try {
                return new RunLimits(this.manual, this.scheduled);
            }
            catch (IllegalArgumentException e) {
                throw new InvalidBody(e.getMessage());
            }
        }
    }

    SchedulerResource(Scheduler scheduler, Access access)
    {
        this.scheduler = scheduler;
        this.access = access;
    }

    @GET
    public Answer<Told> one()
    {
        this.access.checkAdmin();
        return Answer.of(this.told());
    }

    /** For the next starts too, in place of what the configuration tells. What runs goes on. */
    @PUT
    public Answer<Told> resize(Wanted wanted)
    {
        this.access.checkAdmin();
        this.scheduler.resize(wanted.limits());
        return Answer.of(this.told());
    }

    private Told told()
    {
        return new Told(this.scheduler.places(), this.scheduler.scheduledPlaces());
    }
}
