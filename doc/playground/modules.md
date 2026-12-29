# Modules

*Modules* lists every step you can use, with its settings. The documentation has [the same list](../16-all-steps.md), in a shorter form.

![The modules, with how many steps of each kind they have](../images/playground/modules.webp)

Steps come from the [connectors](../../README.md#iv-documentation), and from two modules that only the playground has:

* `chart` draws tables as [charts, maps and networks](../15-playground-steps.md#charts)
* `shop` has the business rules of a made-up shop. It shows what a module for your own application can look like, and comes with [the demo](../14-playground.md#getting-started)

A flow that uses them can still be [written in Java](sharing.md#in-a-java-project), but these steps are only comments there.

You can turn any module off, for example with `PLAYGROUND_MODULES_CRAWL_ENABLED=false`.

## Your Own Modules

You can add steps without changing the playground. Put the JAR of a module in `playground/custom-modules` and restart the playground: its steps are in *Modules* and in *Add a step*, like all the others.

To write one, follow [Your Own Steps](../13-flow-files.md#your-own-steps), in a Maven project of its own:

* Depend on `noleme-flow-connect-module` with the scope `provided`: the playground already has it.
* Put the other libraries that it needs in its JAR, for example with the `maven-shade-plugin`. Each module is a single JAR.
* Start its name with your domain, as in `com.acme`.

A module can also [add variables](../13-flow-files.md#your-own-variables), which the settings of every flow can use.

A few limits to know:

* If the playground also has a library that you use, such as Jackson, your module gets the playground's version.
* The `jdbc` module doesn't find a JDBC driver that is in the folder.
* The steps of other modules can't read your own table classes. Give them a list of maps instead.

If a module can't be loaded, the playground starts without it, and its log says why.

> 🚨 A module can do whatever the playground can, such as reading your files and your secrets. Only add modules that you trust.
