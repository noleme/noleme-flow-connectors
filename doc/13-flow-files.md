# Flows in Files

> 💡 To write flows in a browser rather than by hand, with their graph and their results, try [the playground](14-playground.md).

`noleme-flow-connect-module` runs flows that are described in a YAML or a JSON file.
It is for flows that change without a build, or that a user makes in an interface.

```xml
<dependency>
    <groupId>com.noleme</groupId>
    <artifactId>noleme-flow-connect-module</artifactId>
    <version>0.10</version>
</dependency>
```

The steps come from modules, which the connectors declare.
A module is available as soon as its connector is a dependency too: `noleme-flow-connect-s3` brings `s3.list` or `s3.save`, and so on. Here are [all of them](16-all-steps.md).

> 💡 The other way around, a connector doesn't bring this library: you only have it if you ask for it.

The connections of `jdbc` come from a pool, which has to be a dependency too: `io.agroal:agroal-pool`, along with the driver of your database.

## A File

```yaml
connections:
  shop: { type: files, config: { path: /data/shop } }

steps:
  day:    { type: flow.input-date, config: { key: day } }
  name:   { type: flow.text, config: { text: "orders-${day}.csv" } }
  file:   { type: files.read, in: name }
  orders: { type: dflib.read-csv, in: file }
  totals: { type: dflib.query, in: orders, config: { by: [customer], values: "customer, sum(castAsLong(amount)) as total", sort: total desc } }
  result: { type: flow.collect, in: totals, config: { name: totals } }
```

| | |
|---|---|
| `type` | the module, then its type of step |
| `in` | the step it follows, or a list of them ; `split.left` when a step has several outputs |
| `config` | its settings, where `${day}` is what a run is given for the input `day`, and `${now.date}` is [a variable](#variables) |
| `connection` | which one it uses, when there are several of its type |
| `maxParallelism` | for a step that starts a stream |
| `nonFatal` | `true` for leaving out a value that it fails on |
| `onError` | the outputs that have [what it fails on](#when-a-step-fails) |
| `with` | what it is called through, such as `resilience.retry` |
| `inside` | for a step that is [another flow](#several-flows), what to change in the steps of that one |

Running it takes a few lines:

```java
private static final FlowTypes TYPES = new FlowTypes(FlowModule.all()); // those of the libraries that are there
```

```java
static Output run(Path file, Map<String, String> inputs, SecretResolver secrets) throws Exception
{
    var flow = TYPES.check(FlowDefinition.read(file)).forRun(inputs);

    try (var connections = flow.connect(secrets)) {
        return Flow.createParallel(Concurrency.of(4), flow.build(connections.and())).run(flow.input());
    }
}
```

The output has `totals`, as the file says.

`forRun` reads what the run is given, puts it in the settings that name an input, as `${day}`, and checks them again.

A file can also be in JSON, with the same names. `FlowDefinition.ofYaml(text)` reads either from a text, for flows that are kept elsewhere than in files.

### Variables

`${now.*}`, `${flow.*}` and `${run.*}` [need no input](15-playground-steps.md#variables). Tell the run what they are made from:

```java
var run = new RunContext(Optional.empty(), Optional.of("orders-of-the-day"), Optional.empty(), ZonedDateTime.now());
return TYPES.check(FlowDefinition.read(file)).forRun(inputs, run);
```

With `forRun(inputs)` alone, the date and the time are those of the call, and `flow.*` and `run.*` have no value. For `run.*`, give the run an id and its start: `run.started(id, Instant.now())`. A run that uses a variable without a value has a problem that says so.

You can also [add your own](#your-own-variables).

### Links Between Steps

* A step follows the ones that it names in `in`, whatever their order in the file.
* One that starts a stream, such as `s3.list` or `flow.each`, has the steps after it run for each item. `flow.all`, `flow.collect-all` or `dflib.table-all` go back to a single value.
* `maxParallelism`, on the step that starts a stream, is how many items are handled at once.
* `flow.collect` keeps a value as a result of the run, under a name of your choice.

### When a Step Fails

By default, the run fails. A step can also be tried again, and give the values that it fails on to other steps:

```yaml
connections:
  partner: { type: http, config: { base: "https://partner.example.com/" } }

steps:
  skus:   { type: flow.list, config: { items: [MUG-1, POT-7] } }
  sku:    { type: flow.each, in: skus, maxParallelism: 4 }
  answer:
    type: http.get-each
    in: sku
    config: { path: "products/{}" }
    with: { resilience.retry: { attempts: 3 } }
    onError:
      unknown: { matching: returned 404 }
  found:   { type: commons.parse-json, in: answer }
  result:  { type: flow.collect-all, in: found, config: { name: products } }
  missing: { type: flow.collect-all, in: answer.unknown, config: { name: unknown } }
```

What is in `with` comes from [`resilience`](12-resilience.md#in-a-file).

Each name under `onError` is one more output of the step, here `answer.unknown`. It takes one of these:

| | |
|---|---|
| `{}` | all the failures |
| `{ matching: returned 404 }` | those whose `error` contains this text, or matches this regular expression |
| `{ type: ConnectException }` | those whose exception is of this type or of a subtype. One that caused it counts too |
| `{ if: is-urgent }` | those of the values for which the step `is-urgent` gives `true` |

The name of a type can have its package, as in `java.net.ConnectException`. Nothing tells you if it's misspelled: it then takes no failure.

The outputs are tried in their order in the file, and the first one that takes a failure is the only one to have it. If none does, the run fails.
With `nonFatal: true`, it's left out instead, and logged as a warning, or [told to your application](#following-a-run).

An output gives an item with the fields `error`, a text, and `value`, what the step was given. When the next step needs the value itself, `flow.wait-for` gives it, only once it was refused. Here are the lines of a file that aren't JSON, as they were:

```yaml
steps:
  name:    { type: flow.text, config: { text: orders.jsonl } }
  file:    { type: files.read, in: name }
  lines:   { type: commons.lines, in: file }
  text:    { type: commons.open-text, in: lines }
  orders:  { type: commons.parse-json, in: text, onError: { refused: {} } }
  result:  { type: flow.collect-all, in: orders, config: { name: orders } }
  as-is:   { type: flow.wait-for, in: [lines, orders.refused] }
  refused: { type: flow.collect-all, in: as-is, config: { name: refused } }
```

A branch can also give what the step couldn't: `flow.or` brings it back with the rest.
Like `with` and `nonFatal`, `onError` is for a step that is a single call, and not for one that starts or gathers a stream, a slice or a flow.

## Several Flows

A flow can be a step of another. Its type is then `flows.` followed by its name. It has the inputs of that flow, and its outputs are the results:

```java
static Output runOne(String name, Map<String, FlowDefinition> flows, Map<String, Connection> shared, SecretResolver secrets) throws Exception
{
    var all = new HashMap<String, FlowDefinition>();
    flows.forEach((other, flow) -> all.put(other, flow.within(shared))); // each hides those of the same name with its own

    var flow = TYPES.with(all).check(all.get(name)).forRun(Map.of());
    try (var connections = flow.connect(secrets)) {
        return Flow.createPipeline(flow.build(connections.and())).run(flow.input());
    }
}
```

With a flow named `orders-of-the-day`, another one can have `{ type: flows.orders-of-the-day, in: day }`, and use the result `right` as `orders.right` if that step is named `orders`.

`within` gives a flow the connections that several share. Those that a flow has itself come first.

## Following a Run

A `Watcher` is told what happens in a run, and can hold its streams back:

```java
record Followed(Consumer<String> log, AtomicBoolean isOver) implements Watcher
{
    @Override
    public void failed(String step, DeadLetter<?> letter)
    {
        this.log.accept(step + " left out " + letter.value() + ": " + letter.cause().getMessage());
    }

    /* What a flow.sample was given */
    @Override
    public void saw(String step, String name, int last, Object value)
    {
        this.log.accept(name + ": " + value);
    }

    @Override
    public Pace paceOf(String step)
    {
        return this.isOver.get() ? Pace.STOP : Pace.GO_ON;
    }
}
```

```java
static Output follow(Path file, Watcher watcher, SecretResolver secrets) throws Exception
{
    var flow = TYPES.check(FlowDefinition.read(file)).forRun(Map.of());

    try (var connections = flow.connect(secrets)) {
        return Flow.createPipeline(flow.build(connections.and(FlowTypes.FLOW.with(watcher)))).run(flow.input());
    }
}
```

* `failed` has what a `nonFatal` step left out. What goes to `onError` isn't there.
* `saw` has what goes through each `flow.sample`, such as the last values of a stream that never ends.
* `paceOf` is asked before each item of a stream. `WAIT` holds it back until it's asked again. `STOP` ends it there, and what follows completes with what it gave.
* `flow.streams()` tells which steps can be held back, and `flow.endless()` which ones only stop with the run, such as `kafka.read`.

[Metrics](11-micrometer.md) work as for any other flow, since the runtime is yours.

## Checking

A file is checked before anything runs: the types, the settings, and what goes from a step to the next.
Each problem tells the step and the setting it is about.

```java
static List<Problem> check(Path file)
{
    return TYPES.check(FlowDefinition.read(file)).problems();
}
```

A `Problem` has the `step`, the `setting` and the `message`. Nothing is connected to, so a wrong password or a missing table is only known by a run.

To make an interface for these files:

| | |
|---|---|
| `TYPES.describe()` | the modules, with their steps and their connections. Each has a description in Markdown, and a JSON schema for its settings |
| `TYPES.variables().describe()` | the variables, with a description and an example of each |
| `TYPES.check(flow).inputs()` | what a run is given, with a JSON schema for each |
| `TYPES.check(flow).results()` | the results of a run, with the step that gives each |
| `TYPES.check(flow).inside(step)` | what a slice, or a flow that is a step, is made of |

[The playground](14-playground.md) is made with these.

## A Flow in Java

`TYPES.check(flow).toJava("orders-of-the-day")` writes a flow as a Java class, to go on from there without the file. It has a method that makes the nodes:

```java
public static Results of(S3Client store, LocalDate day)
{
    var orders = Flow.from(() -> day)
        .pipe(new S3ObjectNamed<>("orders", "{}/"))
        .pipe(new S3OpenObjects(store, 3)).content()
        .open(new CommonsGunzip())
        .stream(new CommonsJsonValues())
        .accumulate(new DflibGatherTable<>())
        .accumulate(new DflibStackTables());

    var rightResult = orders
        .pipe(new DflibFilterRows("long(amount) > 0"))
        .collect();
    var wrongResult = orders
        .pipe(new DflibFilterRows("long(amount) <= 0"))
        .collect();

    return new Results(rightResult, wrongResult);
}
```

Its `main` opens the connections, with their secrets from the environment, and runs the flow once with the defaults of its inputs.
[OrdersOfTheDay](../samples/src/main/java/com/noleme/flow/connect/samples/OrdersOfTheDay.java) is the whole class.

It supports the steps of every connector, and [your own](#your-own-steps):

* a flow that is a step is a method of its own, such as `ordersOfTheDay(store, day).right()`
* `${key}` in a setting is the argument that has its value, as in `"reports/" + name + ".csv"` or `pages.intValueExact()`. In SQL, `${key}` stays in the text, and the value is passed separately: `Map.of("day", day)`
* a variable is an argument too. `main` gives the date and the time at which it runs, and a new `run.uid` each time. For `flow.*`, it has what you pass as a `RunContext` to `toJava`, and for [your own variables](#your-own-variables), their example, which you replace
* `flow.sample` logs the first values

If some steps only exist in your application, say which ones: `toJava("orders-of-the-day", type -> type.getPackageName().startsWith("com.example.app"))` writes them as comments, along with the steps that depend on them.

The class doesn't check the minimum and the maximum of an input: they are meant for forms.
If a flow can't be written in Java, you get a `JavaCode.Refused` that says where the problem is. This happens, for example, when a step that is another flow has a `${key}` in its `inside`.

## Secrets

A connection has the names of its secrets rather than their values, as in `accessKey: { secret: STORE_KEY }`.
Values come from a `SecretResolver`:

| | where `STORE_KEY` is |
|---|---|
| `new EnvironmentSecretResolver("FLOW_SECRET_")` | in the environment variable `FLOW_SECRET_STORE_KEY`. The prefix keeps the other variables of the process out of reach |
| `new DirectorySecretResolver(Path.of("secrets"))` | in the file `secrets/STORE_KEY`, such as one that Kubernetes mounts |
| `new CompositeSecretResolver(List.of(first, second))` | in the first one that has it |
| your own | wherever `find(key)` looks for it: a vault, for example |

> 🚨 Whoever can write a file can reach whatever its connections reach, and name any secret that the resolver finds.

## Your Own Steps

A step is a public class: an actor of noleme-flow, such as an `Extractor` or a `Transformer`, or a `Slice`.
The parameters of its constructor are its settings: the schema and the checks are made from them. A module gives the step a name and a description:

```java
public record CallsModule() implements FlowModule<None>
{
    public record Greeting(
        @JsonPropertyDescription("Who is called") String name,
        @JsonPropertyDescription("How many times") @JsonProperty(defaultValue = "1") int times
    ) implements Extractor<String> {
        @Override
        public String extract()
        {
            return ("hello " + this.name + "\n").repeat(this.times);
        }
    }

    @Override
    public ModuleName name()
    {
        return ModuleName.of("com.acme", "calls");
    }

    @Override
    public String description()
    {
        return "Calls people";
    }

    @Override
    public Class<None> needs()
    {
        return None.class;
    }

    @Override
    public List<NodeType<None, ?>> types()
    {
        return List.of(
            NodeType.of("greeting", "What to say", Greeting.class)
        );
    }
}
```

It is found by its name in `META-INF/services/com.noleme.flow.connect.module.FlowModule`:

```
com.noleme.flow.connect.samples.CallsModule
```

And its step can then be used in a file:

```yaml
hello: { type: com.acme.calls.greeting, config: { name: ada, times: 2 } }
```

`FlowModule.all()` finds the modules of the class path, and `FlowModule.in(classLoader)` those of your own class loader. The playground loads the ones that you [put in a folder](playground/modules.md#your-own-modules).

The name of a module starts with a namespace, such as your domain, so that two libraries can't have the same one.
It should never change, as files depend on it. Only the modules of the connectors are written without their namespace in a file.

A setting can be left out if it is an `Optional`, or if it has a `defaultValue`.
Settings that go together are better in a record, which can hold all of its defaults in a public constant named `DEFAULT`, for Java code to use them too.
`CrawlProperties` is an example: the steps that take it mark it `@JsonUnwrapped`, and its settings are then among theirs in a file.

These tell more about a setting:

| | |
|---|---|
| `@JsonPropertyDescription("How many times")` | what it is, in Markdown |
| `@Limits(min = 1, max = 100)` | what a number can be |
| `@Multiline` | a text with several lines, such as a query |
| the type `Secret` | the name of a secret. The module asks the `SecretResolver` for its value when it opens a connection |

`${key}` is replaced with its value before the step receives the text. If this text is code, such as a query, an input could change what it does.
The step can receive the inputs separately instead, with one more parameter: `@InputsOf("sql") Map<String, Object> inputs`. The text then keeps its `${key}`, and the step decides what to do with each value.
Such a class also has the same constructor without this parameter. `JdbcQueryRows` is an example.

A setting can also be one of several records. Its type is then an interface, with Jackson's `@JsonTypeInfo(use = Id.NAME, property = "provider")` and `@JsonSubTypes`:
the setting `provider` tells which record it is, and the page shows the settings of that one. `Provider`, for [agents](19-agent.md#in-a-file), is an example.

The class says the rest: what goes in and out, and what kind of step it is.

* a `Transformer` that gives something `AutoCloseable` is opened, and one that gives a `Generator` starts a stream
* a `BiTransformer` joins two values, whose names follow its class: `NodeType.of("write", "Writes bytes as an object", S3WriteObject.class, "bytes", "to")`
* a slice can't be a record: compile it with `-parameters`, so that the names of its settings are known
* if a class has several constructors, `@JsonCreator` tells which one takes the settings
* a slice that starts a stream is declared with `NodeType.ofStream`, so that a run can hold it back, or with `NodeType.ofEndlessStream` if it only stops with the run
* for a step that takes anything, `Items` reads what the others give: `Items.fields(item)` has the fields of an item, and `Items.each(value)` the items of a list or the rows of a table

The same class goes in a flow that is written in Java: `Flow.from(new Greeting("ada", 2))`.

A wrapper, which steps name in `with`, is also a class: it implements `Wrapper`. A module lists its wrappers in `wrappers()`, with `WrapperType.of("retry", "Calls a step again after a failure", ResilienceRetry.class)`.

A module whose steps need a client says how to make it from a connection, in `connection()`: `new ConnectionType<>("A store of objects", S3Store.class, S3Store::open)` has a record of settings, and the function that opens it with the secrets. A step then takes the client in its constructor, next to its settings. The one of [`s3`](/s3/src/main/java/com/noleme/flow/connect/s3/module/S3Module.java) is a good example.

## Your Own Variables

A variable has a name, a description, an example, and a function that gives its value for a run:

```java
public record Quarter() implements VariableProvider
{
    @Override
    public String name()
    {
        return "acme.quarter";
    }

    @Override
    public String description()
    {
        return "The quarter of the run";
    }

    @Override
    public Object example()
    {
        return "2026-Q4";
    }

    @Override
    public Optional<?> valueFor(RunContext run)
    {
        return Optional.of(run.at().getYear() + "-Q" + run.at().get(IsoFields.QUARTER_OF_YEAR));
    }
}
```

There are two ways to add it:

* in a module, for all the applications that have this module: `variables()` returns `List.of(new Quarter())`, next to `types()`
* in your application only: `new FlowTypes(FlowModule.all(), List.of(new Quarter()))`

Any setting can then use `${acme.quarter}`.

* A name can only be used once: `new FlowTypes(…)` fails if two variables have the same one. Start yours with a word of your own, such as `acme`.
* Flows are checked with the example before they run. It's a `String`, a `BigDecimal` or a `LocalDate`, and the values have to be of the same class.
* `RunContext` has the time of the run, and when they are known, the id, the name and the title of the flow, and the id and the start of the run. Return `Optional.empty()` if there is no value: the run is then refused.
