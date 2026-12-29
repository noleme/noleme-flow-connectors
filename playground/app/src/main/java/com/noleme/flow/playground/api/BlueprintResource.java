package com.noleme.flow.playground.api;

import com.noleme.flow.playground.sample.Blueprint;
import com.noleme.flow.playground.sample.SampleFlows;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import java.util.List;

/** What the first page shows. */
@Path("api/blueprints")
public class BlueprintResource
{
    private final SampleFlows samples;

    BlueprintResource(SampleFlows samples)
    {
        this.samples = samples;
    }

    @GET
    public Answer<List<Blueprint>> all()
    {
        return Answer.of(this.samples.blueprints());
    }
}
