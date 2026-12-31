package com.noleme.flow.connect.module.variable;

import com.noleme.flow.Flow;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.graph.Checked;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.type.NodeType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class VariablesTest
{
    private static final FlowTypes TYPES = new FlowTypes(List.of(new Shop()), List.of(new Fixed("app.rate", new BigDecimal("1.20"), _ -> Optional.of(new BigDecimal("1.50")))));
    private static final RunContext RUN = new RunContext(Optional.of("f1"), Optional.of("orders"), Optional.of("The orders"), ZonedDateTime.parse("2027-01-06T00:30:00+01:00[Europe/Paris]"));

    private static Checked textOf(FlowTypes types, String text)
    {
        return types.check(FlowDefinition.ofYaml("steps: { text: { type: flow.text, config: { text: '" + text + "' } }, result: { type: flow.collect, in: text, config: { name: text } } }"));
    }

    private static Object run(Checked flow) throws Exception
    {
        return Flow.createPipeline(flow.build()).run(flow.input()).get("text");
    }

    private static List<String> told(List<Problem> problems)
    {
        return problems.stream().map(Problem::toString).toList();
    }

    @Test
    void aSettingUsesThoseOfEveryFlowOfAModuleAndOfTheApplication() throws Exception
    {
        var flow = textOf(TYPES, "${now.date} ${now.time} ${flow.uid} ${flow.name} ${flow.title} ${shop.season} ${ app.rate }, not $${now.date}");
        assertEquals(List.of(), flow.problems());
        assertEquals(List.of(), flow.inputs());
        assertThrows(IllegalStateException.class, flow::build);
        assertEquals("2027-01-06 00-30-00 f1 orders The orders winter 1.50, not ${now.date}", run(flow.forRun(Map.of(), RUN)));
    }

    /* It was for a time, and starts later */
    @Test
    void whatIsKnownOnceARunStartsHasNoValueBefore() throws Exception
    {
        var flow = textOf(TYPES, "${now.instant} ${run.uid} ${run.started-at}");
        assertEquals(List.of(), flow.problems());
        var started = RUN.started("r1", Instant.parse("2027-01-05T23:42:10.123456Z"));
        assertEquals("2027-01-05T23:30:00Z r1 2027-01-05T23:42:10Z", run(flow.forRun(Map.of(), started)));
        assertEquals("r1", run(textOf(TYPES, "${run.uid}").forRun(Map.of(), started.named("other"))));
        assertEquals(List.of("run.uid", "run.started-at"), flow.forRun(Map.of(), RUN).problems().stream().map(problem -> problem.message().replaceAll(".*\\$\\{(.*)}, and this run has no value for it.*", "$1")).toList());
    }

    @Test
    void aFlowThatIsAStepHasThoseOfTheOneThatRuns() throws Exception
    {
        var inner = FlowDefinition.ofYaml("steps: { text: { type: flow.text, config: { text: 'in ${flow.name} on ${now.date}' } }, out: { type: flow.collect, in: text, config: { name: out } } }");
        var flow = TYPES.with(Map.of("inner", inner)).check(FlowDefinition.ofYaml("steps: { used: { type: flows.inner }, result: { type: flow.collect, in: used, config: { name: text } } }"));
        assertEquals("in orders on 2027-01-06", run(flow.forRun(Map.of(), RUN)));
    }

    @Test
    void aRunIsToldOfAVariableWithoutAValue()
    {
        var flow = textOf(TYPES, "${flow.name}");
        assertEquals(List.of(), flow.problems());
        assertEquals(List.of("text text: has ${flow.name}, and this run has no value for it. The name that other flows use the flow by. It has none until it is saved"),
            told(flow.forRun(Map.of(), RunContext.now()).problems()));

        var broken = new FlowTypes(List.of(), List.of(new Fixed("a.b", "text", _ -> { throw new IllegalStateException("away"); }), new Fixed("a.c", "text", _ -> Optional.of(1))));
        assertEquals(List.of("text text: has ${a.b}, and its value can't be told: away", "text text: has ${a.c}, and its value is a Integer, where its example is a String"),
            told(textOf(broken, "${a.b} ${a.c}").forRun(Map.of(), RUN).problems()));
        var unknown = List.of("text text: has ${now.nope}, and there is no input or variable of that name. To write this text as it is, use $${now.nope}");
        assertEquals(unknown, told(textOf(TYPES, "${now.nope}").problems()));
        assertEquals(unknown, told(textOf(TYPES, "${now.nope}").forRun(Map.of(), RUN).problems()));
        /* No one asks for the others */
        assertEquals(List.of(), textOf(broken, "none").forRun(Map.of(), RUN).problems());
    }

    @Test
    void anInputIsNotAVariable()
    {
        var flow = TYPES.check(FlowDefinition.ofYaml("steps: { day: { type: flow.input-date, config: { key: now.date } }, other: { type: flow.input-string, config: { key: other, default: '${now.date}' } } }"));
        assertEquals(List.of("other default: has ${now.date}, and an input can't use a variable", "day key: is now.date, which is a variable: give this input another name"), told(flow.problems()));
    }

    @Test
    void aNameIsUsedOnce()
    {
        var again = new Fixed("shop.season", "summer", _ -> Optional.empty());
        assertEquals("two variables are named shop.season", assertThrows(IllegalArgumentException.class, () -> new FlowTypes(List.of(new Shop()), List.of(again))).getMessage());
        assertEquals("two variables are named now.date", assertThrows(IllegalArgumentException.class, () -> new FlowTypes(List.of(), List.of(new Fixed("now.date", "a", _ -> Optional.empty())))).getMessage());
        assertThrows(IllegalArgumentException.class, () -> new VariableRegistry(List.of(new Fixed("a b", "a", _ -> Optional.empty()))));
        assertThrows(IllegalArgumentException.class, () -> new VariableRegistry(List.of(new Fixed("a.b", 1, _ -> Optional.empty()))));
    }

    @Test
    void aTextOfTheApplicationIsFilled()
    {
        assertEquals("orders-2027-01-06 at 1.50, ${else}", TYPES.variables().fill("${flow.name}-${now.date} at ${app.rate}, ${else}", RUN));
        assertEquals("there is no value for ${flow.name}", assertThrows(IllegalStateException.class, () -> TYPES.variables().fill("${flow.name}", RunContext.now())).getMessage());
        assertEquals(List.of("now.date", "now.time", "now.instant", "flow.uid", "flow.name", "flow.title", "run.uid", "run.started-at", "shop.season", "app.rate"), TYPES.variables().describe().stream().map(one -> one.name()).toList());
    }

    private record Fixed(String name, Object example, Function<RunContext, Optional<?>> value) implements VariableProvider
    {
        @Override
        public String description()
        {
            return "Of the shop";
        }

        @Override
        public Optional<?> valueFor(RunContext run)
        {
            return this.value.apply(run);
        }
    }

    /** A module that only has a variable. */
    private static final class Shop implements FlowModule<None>
    {
        @Override
        public ModuleName name()
        {
            return ModuleName.of(ModuleName.NOLEME, "shop");
        }

        @Override
        public String description()
        {
            return "A shop";
        }

        @Override
        public Class<None> needs()
        {
            return None.class;
        }

        @Override
        public List<NodeType<None, ?>> types()
        {
            return List.of();
        }

        @Override
        public List<VariableProvider> variables()
        {
            return List.of(new Fixed("shop.season", "summer", run -> Optional.of(run.at().getMonthValue() == 1 ? "winter" : "summer")));
        }
    }
}
