package com.noleme.flow.connect.module.graph;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.CompilationException;
import com.noleme.flow.connect.module.FlowModule.Resource;
import com.noleme.flow.connect.module.code.JavaCode;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.description.Inside;
import com.noleme.flow.connect.module.description.RunInput;
import com.noleme.flow.connect.module.internal.build.NodeBuilder;
import com.noleme.flow.connect.module.internal.build.Resources;
import com.noleme.flow.connect.module.internal.check.Catalogue;
import com.noleme.flow.connect.module.internal.check.CheckedFlow;
import com.noleme.flow.connect.module.internal.check.FlowCheck;
import com.noleme.flow.connect.module.internal.check.ReadyStep;
import com.noleme.flow.connect.module.internal.code.JavaWriter;
import com.noleme.flow.connect.module.internal.describe.Insides;
import com.noleme.flow.connect.module.run.StepPath;
import com.noleme.flow.connect.module.run.Watcher;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.type.NodeType;
import com.noleme.flow.connect.module.variable.RunContext;
import com.noleme.flow.io.input.Input;
import com.noleme.flow.node.Node;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.function.Predicate;

/**
 * A flow that was looked at once, by {@link FlowTypes#check}: what is wrong with it, what its runs take and give, and how to make
 * its nodes. It holds no resource.
 */
public final class Checked
{
    private final CheckedFlow flow;
    private final Catalogue catalogue;
    private final Optional<Input> input;

    private static final Logger logger = LoggerFactory.getLogger(Checked.class);

    Checked(CheckedFlow flow, Catalogue catalogue, Optional<Input> input)
    {
        this.flow = flow;
        this.catalogue = catalogue;
        this.input = input;
    }

    public FlowDefinition definition()
    {
        return this.flow.definition();
    }

    /** Everything that is wrong, by step, as far as can be told without a resource. The connections that no step uses aren't looked at. */
    public List<Problem> problems()
    {
        return this.flow.problems();
    }

    /**
     * What noleme-flow says of the whole, such as two streams that can't be joined. It opens the connections for that, and closes
     * them. Of a flow that waits for what only a run gives, only the connections are told.
     *
     * @param given what the modules need that has no connection, as for {@link #build}
     */
    public List<Problem> problemsOfNodes(SecretResolver secrets, Resource<?>... given)
    {
        try (var connections = this.connect(secrets)) {
            if (this.flow.awaited().isEmpty())
                Flow.createPipeline(NodeBuilder.build(this.flow, Resources.of(this.catalogue, connections.and(given))));
            return List.of();
        }
        catch (InvalidFlow e) {
            return e.problems();
        }
        catch (CompilationException e) {
            return List.of(new Problem(StepPath.stepOf(e.getMessage()), Optional.empty(), e.getMessage()));
        }
        /* Nothing is wrong with the flow itself */
        catch (Exception e) {
            logger.warn("The connections of a flow that was checked can't be closed", e);
            return List.of();
        }
    }

    /** What its runs have to be given, in the order of its steps. Those of a step that has a problem aren't there. */
    public List<RunInput> inputs()
    {
        return this.flow.inputs().values().stream()
            .map(asked -> new RunInput(asked.input().key(), asked.input().schema(), asked.step(), this.flow.takersOf(asked.input().key())))
            .toList()
        ;
    }

    /** The step that keeps each of the results of its runs, by the name of the result, in the order of its steps. */
    public SequencedMap<String, String> results()
    {
        SequencedMap<String, String> steps = new LinkedHashMap<>();
        this.flow.results().forEach((name, result) -> steps.put(name, result.step()));
        return steps;
    }

    /** The steps whose streams a {@link Watcher} gives the pace of. One of a flow that is a step comes after that: {@code orders/split}. */
    public List<String> streams()
    {
        return this.flow.stepsOf(NodeType::hasPace).toList();
    }

    /** The steps whose streams only end with the run, told as those of {@link #streams}. Without any, a run ends by itself. */
    public List<String> endless()
    {
        return this.flow.stepsOf(NodeType::isEndless).toList();
    }

    /** The flows that it uses, those of the flows it uses too, by their type. */
    public Map<String, FlowDefinition> used()
    {
        return this.catalogue.usedBy(this.flow.definition());
    }

    /**
     * The same flow in Java: a class that makes its nodes from the clients of its connections and its inputs, with a {@code main} that runs it once.
     * A flow that it uses as a step is a method of that class. What can't be written is told in {@link JavaCode.Refused}.
     *
     * @param name that of the flow, such as {@code orders-of-the-day}, which the class is named after
     */
    public JavaCode toJava(String name)
    {
        return this.toJava(name, _ -> false);
    }

    /**
     * The same, for an application with steps of its own that the code won't have. They are comments there, as what needs them.
     *
     * @param isOwn whether a class is only in this application
     */
    public JavaCode toJava(String name, Predicate<Class<?>> isOwn)
    {
        return this.toJava(name, isOwn, RunContext.now());
    }

    /**
     * The same, for a flow that uses variables. Each is an argument of the class. Its {@code main} gives the time that it runs at, what is known here of
     * the flow, and the example of any other variable, to replace.
     *
     * @param flow if it has no name, that is the one above
     */
    public JavaCode toJava(String name, Predicate<Class<?>> isOwn, RunContext flow)
    {
        return JavaWriter.write(this.flow, this.catalogue, name, isOwn, flow.name().isPresent() ? flow : flow.named(name));
    }

    /**
     * The same flow for one run, checked with the values that it is given.
     *
     * @param written what someone typed for each input. One that is blank or missing takes its default
     * @throws InvalidFlow with every input that has no value, or a wrong one
     */
    public Checked forRun(Map<String, String> written)
    {
        return this.forRun(written, RunContext.now());
    }

    /**
     * The same, for an application that knows more of the run.
     *
     * @param run what its variables are made from, such as {@code ${flow.name}}. One that has no value then is a problem
     */
    public Checked forRun(Map<String, String> written, RunContext run)
    {
        var given = this.flow.read(written);
        return new Checked(FlowCheck.of(this.flow, this.catalogue, given, run), this.catalogue, Optional.of(given));
    }

    /** What to run its nodes with. */
    public Input input()
    {
        return this.input.orElseGet(Input::empty);
    }

    /**
     * Opens the connections that its steps use, for one runtime. Nothing is asked of the other side yet.
     *
     * @return for {@link #build}, and to close
     * @throws InvalidFlow with each that can't be opened, such as one whose secret isn't there
     */
    public OpenConnections connect(SecretResolver secrets)
    {
        return OpenConnections.open(this.flow, this.catalogue, secrets);
    }

    /**
     * New nodes, at each call.
     *
     * @param given what the modules need, by hand or from {@link #connect}: only those that the flow uses have to be there. Without
     *              {@link FlowTypes#FLOW}, what fails in a step that says {@code nonFatal} is only logged
     * @throws InvalidFlow with everything that is wrong, by step
     * @throws IllegalStateException if its settings name an input or a variable, and it isn't {@linkplain #forRun for a run}
     */
    public Node[] build(Resource<?>... given)
    {
        if (this.input.isEmpty() && this.flow.problems().isEmpty() && this.flow.awaited().isEmpty() && this.flow.taken().values().stream().anyMatch(taken -> !taken.isEmpty()))
            throw new IllegalStateException("its settings name the inputs or the variables of a run: call forRun first");
        return NodeBuilder.build(this.flow, Resources.of(this.catalogue, given));
    }

    /**
     * The nodes that a step makes, whether or not the rest of its flow is right. Nothing runs. For a flow, its steps are told instead.
     *
     * @param given what its module needs, by hand or from {@link #connect} on the step {@linkplain FlowDefinition#alone alone}
     * @throws InvalidFlow if it isn't there, or if its type or its settings are wrong
     */
    public Inside inside(String step, Resource<?>... given)
    {
        var alone = FlowCheck.of(FlowCheck.filled(this.flow.definition(), this.catalogue).alone(step), this.catalogue);
        var awaited = this.flow.awaited().stream().filter(problem -> problem.step().filter(step::equals).isPresent()).toList();
        try {
            return switch (alone.steps().get(step)) {
                case null -> throw new InvalidFlow(!awaited.isEmpty() ? awaited : alone.problems().isEmpty() ? List.of(Problem.ofFlow("there is no step " + step)) : alone.problems());
                case ReadyStep.OfModule<?, ?> one -> Insides.of(one, Resources.of(this.catalogue, given));
                case ReadyStep.OfFlow used -> Insides.of(FlowCheck.of(used.type(), this.catalogue), used.flow().taken(), this.catalogue);
            };
        }
        catch (Exception e) {
            throw e instanceof InvalidFlow told ? told : new InvalidFlow(List.of(Problem.ofFlow(InvalidFlow.firstLine(e))));
        }
    }
}
