# Retries & Time Limits

`noleme-flow-connect-resilience4j` calls the steps of a flow through [resilience4j](https://resilience4j.readme.io): again after a failure, for a limited time, or not at all while a service is down.
It relies on [`with`](https://github.com/noleme/noleme-flow/blob/master/doc/03-control-flow-interruption.md#with), and has no policy of its own: attempts, waits and thresholds are configured with resilience4j itself.

```xml
<dependency>
    <groupId>com.noleme</groupId>
    <artifactId>noleme-flow-connect-resilience4j</artifactId>
    <version>0.9.0</version>
</dependency>
```

It requires `noleme-flow` 0.20+, as there is no `with` before that.

> 🚨 Only the step right before `with` is called again, with the same input, and an input that was partially read stays that way.
> In `.open(FlowHttp.get(client)).pipe(InputStream::readAllBytes).with(FlowResilience.retry(retry))`, if the connection drops halfway the second attempt reads on from there, and gives the end of the content **without any error**.
> Opening and reading have to be a single step, as in all the examples below.

## Wrappers

| wrapper | what it takes | |
|---|---|---|
| `FlowResilience.limit(limiter)` | a `TimeLimiter` | gives up on a call after some time, and interrupts it |
| `FlowResilience.breaker(breaker)` | a `CircuitBreaker` | once too many calls have failed, fails at once for a while instead of calling |
| `FlowResilience.retry(retry)` | a `Retry` | calls again after a failure |

Asking an API for each order, when that API is sometimes slow and sometimes down, looks something like this:

```java
static Recipient<Collection<Order>> ask(HttpClient client, List<URI> orders, TimeLimiter limiter, CircuitBreaker breaker, Retry retry)
{
    return Flow.stream(() -> new IterableGenerator<>(orders)).setMaxParallelism(4)
        .pipe(FlowHttp.getBytes(client)) // opens the response and reads it, as a single step
            .with(FlowResilience.limit(limiter))
            .with(FlowResilience.breaker(breaker))
            .with(FlowResilience.retry(retry))
        .pipe(FlowJson.parseBytes(Order.class))
        .accumulate()
        .collect()
    ;
}
```

Each wrapper goes around the ones before it, and this order is typically the one you want:

* the limit is for each attempt, rather than for all of them and the waits in between
* the breaker counts each attempt, including the ones that took too long
* the retry is told about both

> 🚨 Said before `limit`, a `breaker` doesn't count the calls that take too long: all it can see is an interrupt.

The `Retry` is a plain resilience4j one, created once and shared by all runs:

```java
static Retry patient()
{
    return Retry.of("orders", RetryConfig.custom()
        .maxAttempts(4)
        .intervalFunction(IntervalFunction.ofExponentialRandomBackoff(Duration.ofMillis(100), 2))
        .ignoreExceptions(CallNotPermittedException.class) // the breaker is open, and won't have closed by the next attempt
        .build()
    );
}
```

> 💡 By default, a `Retry` makes 3 attempts and waits for half a second between them, whatever the exception is.
> An order that doesn't exist won't exist at the next attempt either, `ignoreExceptions` and `retryOnException` are there for leaving such failures out.

### Stopping a Run

`retry::executeCallable` is a valid `Wrapper` as well, and compiles just as well, but it shouldn't be used directly.
Interrupting the thread that called `run` is how a run is stopped, and for resilience4j an `InterruptedException` is a failure like any other:

| when the run is stopped | resilience4j's own methods | `FlowResilience` |
|---|---|---|
| during an attempt | the retry tries again, and the run may go on to its end | the run stops |
| during a call that goes through a breaker | counted as a failure | not counted |
| during a call that has a time limit | the run stops, the actor isn't told and goes on | the run stops, the actor is interrupted |

The run then ends in the same way as [without a wrapper](https://github.com/noleme/noleme-flow/blob/master/doc/03-control-flow-interruption.md#nonfatal): `nonFatal` isn't told, and `orElse` isn't used.

### Rate Limiters & Bulkheads

These don't have any of the issues above, so there is nothing for them in this library: use them as they are, with `resilience4j-ratelimiter` or `resilience4j-bulkhead`.

```java
static Recipient<Collection<byte[]>> notTooOften(HttpClient client, List<URI> uris, RateLimiter rate, Retry retry)
{
    return Flow.stream(() -> new IterableGenerator<>(uris)).setMaxParallelism(4)
        .pipe(FlowHttp.getBytes(client))
            .with(rate::executeCallable)
            .with(FlowResilience.retry(retry))
        .accumulate()
        .collect()
    ;
}
```

As the rate limiter comes first, each attempt waits for its turn.

## Several Steps in One

Reading a whole response in memory isn't an option for large files.
A step can also open, read and write, in which case each attempt starts over with a response of its own:

```java
static Recipient<Collection<Path>> download(HttpClient client, List<URI> uris, Path directory, Retry retry)
{
    var get = FlowHttp.get(client);
    var target = FlowFile.within(directory);
    var write = FlowFile.writeStream();

    return Flow.stream(() -> new IterableGenerator<>(uris)).setMaxParallelism(4)
        .pipe(uri -> {
            try (var response = get.transform(uri)) {
                return write.transform(response, target.transform(uri.getPath().substring(1)));
            }
        }).with(FlowResilience.retry(retry))
        .accumulate()
        .collect()
    ;
}
```

`FlowFile.writeStream` only gives its name to a file that is complete, so an attempt that fails leaves nothing behind.

Not all effects are that harmless.
A request that timed out may very well have been received, so the same thing can happen twice: a payment, a line in a file, a row in a table.
Nothing here can know about it, only add a `retry` to a step that can be done again, e.g. an `insert` with an [`on conflict`](/doc/05-jdbc.md#writing).

## When All Attempts Have Failed

Once the wrappers have given up, the step fails with the last exception, and the run with it.
`nonFatal` and `orElse` work as they do for any other step:

```java
static Recipient<Order[]> withBackup(HttpClient client, URI orders, Path backup, TimeLimiter limiter, Retry retry)
{
    var resilient = FlowResilience.limit(limiter).andThen(FlowResilience.retry(retry)); // for several steps to share

    return Flow.from(() -> orders)
        .pipe(FlowHttp.getBytes(client)).with(resilient).nonFatal(letter -> System.err.println("using the backup: " + letter.cause().getMessage()))
        .orElse(() -> Files.readAllBytes(backup))
        .pipe(FlowJson.parseBytes(Order[].class))
        .collect()
    ;
}
```

`andThen` makes a single wrapper out of several, in the same order as successive calls to `with`.

## Trying Again on a Result

A `Retry` can also look at what a step returned:

```java
record Export(String status) {}

static Recipient<Export> untilReady(HttpClient client, URI export)
{
    var get = FlowHttp.getBytes(client);
    var parse = FlowJson.parseBytes(Export.class);
    var retry = Retry.of("export", RetryConfig.custom()
        .maxAttempts(100)
        .waitDuration(Duration.ofMillis(200))
        .retryOnResult(result -> result instanceof Export(var status) && status.equals("pending"))
        .failAfterMaxAttempts(true) // otherwise, the last result goes on even if it is still pending
        .build()
    );
    return Flow.from(() -> export)
        .pipe(uri -> parse.transform(get.transform(uri))).with(FlowResilience.retry(retry))
        .collect()
    ;
}
```

> 🚨 The predicates of `retryOnResult` and `recordResult` receive more than what the step returns: when an actor [interrupts its branch](https://github.com/noleme/noleme-flow/blob/master/doc/03-control-flow-interruption.md#interruption), they are given an internal object that stands for it, and a sink gives `null`.
> They have to start with an `instanceof`, and say `false` for anything they don't know.
> With `RetryConfig.<Export>custom()` and `export -> export.status().equals("pending")`, an interruption would fail with a `ClassCastException`.

Aside from these predicates, an interruption is never tried again, and a breaker counts it as a success.

## Time Limits

A `TimeLimiter` needs the step to run on another thread, `limit` starts a virtual one for each call.
The MDC of your logger follows it there, other thread-locals don't.

When the time is up the actor is interrupted, and the step fails at once with a `TimeoutException`.
Most calls that wait for something end when they are interrupted, including the ones of the JDK's `HttpClient`, but nothing can force an actor to.

> 🚨 An actor that ignores the interrupt goes on in the background: beside its next attempt if there is one, and possibly after the end of the run.
> If it has effects, they can happen long after the step was reported as failed.

What it opens too late is still closed: `open` can have a limit like any other step.

> 💡 A limit is also what protects a flow from an HTTP response that [never ends](/doc/02-commons.md#what-can-go-wrong).

## With Failsafe

[Failsafe](https://failsafe.dev) composes its policies by itself, and already ends properly when a run is stopped.
There is no library for it, a few lines are enough:

```java
static Wrapper through(FailsafeExecutor<Object> failsafe)
{
    return step -> {
        try {
            return failsafe.get(step::call);
        }
        /* It wraps checked exceptions, this gives back the one of the actor */
        catch (FailsafeException e) {
            throw e.getCause() instanceof Exception cause ? cause : e;
        }
    };
}
```

Which is then used as `.with(through(Failsafe.with(retryPolicy, timeout)))`. In Failsafe, the policy that comes first is the outermost.

There are two differences to keep in mind:

* a `Timeout` runs the step on the same thread, so it waits for an actor which ignores interrupts, and it only interrupts the others if it is built with `withInterrupt()`
* a `CircuitBreaker` counts a run that is stopped as a failure, unless it has `handleIf(e -> !(e instanceof InterruptedException))`

## What Can Go Wrong

| | |
|---|---|
| a step reads what another one opened, and is tried again | the end of the content is taken for all of it, without an error ; open and read in a single step |
| an attempt fails after it had an effect | the effect happens twice |
| many items wait for their next attempt | a step that waits keeps its place in `setMaxParallelism` and in the `Concurrency` of the runtime, so the rest of the flow may have to wait as well ; a breaker makes them fail at once instead |
| the pipeline runtime waits for an attempt | everything waits, as there is a single thread |
| an actor catches the interrupt and throws something else, without interrupting its thread again | it can't be told apart from a failure, and the step is tried again ; with a `limit` before the `retry`, the run stops |
| a generator or an accumulator has to be tried again | they don't have a `with` ; wrap the call within the actor, or do it in a step of its own |
