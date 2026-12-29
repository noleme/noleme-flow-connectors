package com.noleme.flow.connect.samples;

import com.noleme.flow.Concurrency;
import com.noleme.flow.Flow;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.io.output.Output;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

final class GraphSamples
{
    private GraphSamples() {}

    private static final FlowTypes TYPES = new FlowTypes(FlowModule.all()); // those of the libraries that are there

    /**
     * Tells what is wrong in a file, by step and by setting. Nothing runs, and nothing is connected to.
     */
    static List<Problem> check(Path file)
    {
        return TYPES.check(FlowDefinition.read(file)).problems();
    }

    /**
     * Runs the flow that a file describes.
     */
    static Output run(Path file, Map<String, String> inputs, SecretResolver secrets) throws Exception
    {
        var flow = TYPES.check(FlowDefinition.read(file)).forRun(inputs);

        try (var connections = flow.connect(secrets)) {
            return Flow.createParallel(Concurrency.of(4), flow.build(connections.and())).run(flow.input());
        }
    }
}
