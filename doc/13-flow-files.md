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
A module is there as soon as its connector is a dependency next to this one: `noleme-flow-connect-s3` brings `s3.list` or `s3.save`, and so on. Here are [all of them](16-all-steps.md).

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
| `config` | its settings, where `${day}` is what a run is given for the input `day` |
| `connection` | which one it uses, when there are several of its type |
| `maxParallelism` | for a step that starts a stream |
| `nonFatal` | `true` for leaving out a value that it fails on |
| `with` | what it is called through, such as `resilience.retry` |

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

What fails in a step that says `nonFatal: true` is logged as a warning. To be told instead, give a `Watcher`: `flow.build(connections.and(FlowTypes.FLOW.with(watcher)))`.

## Checking

A file is checked before anything runs: the types, the settings, and what goes from a step to the next.
Each problem tells the step and the setting it is about.

```java
static List<Problem> check(Path file)
{
    return TYPES.check(FlowDefinition.read(file)).problems();
}
```

`describe()` gives all the types there are, with a JSON schema for the settings of each, for an interface to be made of.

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

It takes the steps of every connector, and [your own](#your-own-steps):

* a flow that is a step is a method of its own, such as `ordersOfTheDay(store, day).right()`
* `${key}` in a setting is the argument that has its value, as in `"reports/" + name + ".csv"` or `pages.intValueExact()`
* `flow.sample` logs the first values

The minimum and the maximum of an input aren't checked there: they are for who fills in a form.
For what it can't write, it gives a `JavaCode.Refused` that tells where. One such case is `${key}` in what a step changes `inside` the flow that it is.

## Secrets

A connection has the names of its secrets rather than their values, as in `accessKey: { secret: STORE_KEY }`.
Values come from a `SecretResolver`: `EnvironmentSecretResolver`, `DirectorySecretResolver`, both with a `CompositeSecretResolver`, or your own.

> 🚨 Whoever can write a file can reach whatever its connections reach, and name any secret that the resolver finds.

## Your Own Steps

A step is a public class: an actor of noleme-flow, such as an `Extractor` or a `Transformer`, or a `Slice`.
What its constructor takes is its settings, which its schema and its checks are made from. A module gives it a name and a description:

```java
public record CallsModule() implements FlowModule<None>
{
    public record Greeting(
        @JsonPropertyDescription("Who is called") String name,
        @JsonPropertyDescription("How many times") @JsonProperty(defaultValue = "1") int times
    ) implements Extractor<String>
    {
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

`FlowModule.all()` finds the modules of the class path, and `FlowModule.in(classLoader)` those of a class loader of yours. The playground loads the ones that you [put in a folder](14-playground.md#your-own-modules).

The name of a module starts with a namespace, such as your domain, for two libraries not to have the same one.
It should never change, as files depend on it. The modules of the connectors are the only ones that go without theirs in a file.

A setting can be left out if it is an `Optional`, or if it has a `defaultValue`.
Settings that go together are better in a record, which can hold all of its defaults in a public constant named `DEFAULT`, for Java code to use them too.
`CrawlProperties` is an example: the steps that take it mark it `@JsonUnwrapped`, and its settings are then among theirs in a file.

A setting can also be one of several records. Its type is then an interface, with Jackson's `@JsonTypeInfo(use = Id.NAME, property = "provider")` and `@JsonSubTypes`:
the setting `provider` tells which record it is, and the page shows the settings of that one. `Provider`, for [agents](19-agent.md#in-a-file), is an example.

The class says the rest: what goes in and out, and what kind of step it is.

* a `Transformer` that gives something `AutoCloseable` is opened, and one that gives a `Generator` starts a stream
* a `BiTransformer` joins two values, whose names follow its class: `NodeType.of("write", "Writes bytes as an object", S3WriteObject.class, "bytes", "to")`
* a slice can't be a record: compile it with `-parameters`, for the names of its settings to be known
* if a class has several constructors, `@JsonCreator` tells which one takes the settings

The same class goes in a flow that is written in Java: `Flow.from(new Greeting("ada", 2))`.

What a step is called `with` is a class as well, which implements `Wrapper`. A module gives them in `wrappers()`, with `WrapperType.of("retry", "Calls a step again after a failure", ResilienceRetry.class)`.

A module whose steps need a client says how to make it from a connection, in `connection()`. A step then takes the client in its constructor, next to its settings. The one of [`s3`](/s3/src/main/java/com/noleme/flow/connect/s3/module/S3Module.java) is a good example.
