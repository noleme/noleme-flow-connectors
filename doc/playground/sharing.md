# Sharing a Flow

*Share*, next to the name of a flow in [the playground](../14-playground.md), gives you its text, to copy or download.

| To share it with | |
|---|---|
| someone who uses the same playground | send them the address of its page. They need [a role](team.md#who-can-do-what) in its workspace |
| someone who has another playground | [send it as a file](#as-a-file) |
| a Java project | [run it as a class](#in-a-java-project), without the playground |
| a program, whatever its language | [make it an API](schedules-and-apis.md#calling-a-flow-from-a-program) |

## As a File

**You:** open the flow, choose *Share*, then *YAML* and *Download*. Send them the file. *JSON* works too, but loses the comments.

![A flow as YAML, in the window of Share](../images/playground/share.webp)

**The other person:** in *Flows*, choose *New flow*, then *From YAML*. Pick the file or paste the text, and choose *Create*. The flow opens, and *Save* asks for its name.

![The import of a flow, from its YAML](../images/playground/share-import.webp)

### What Isn't in the File

The file has the steps, their settings and the connections of the flow itself. These stay behind:

* **The connections of the workspace.** The other workspace needs one with the same name and the same type.
* **The values of the secrets.** The file only has their names, so give them [their values](connections.md) on the other server.
* **The flows that it uses as steps.** Share them too, and save them under the same names.
* **Its schedule, its API, its versions and its runs.**

Once imported, *Debug* lists the connections and the flows that are missing.

## In a Java Project

*Share* also writes the flow as a Java class, which runs without the playground. You need Java 25 or later, and [Maven](https://maven.apache.org/install.html). `mvn -version` tells whether you have both.

These steps use a small flow as an example, `strongest-earthquakes`. It lists the strongest earthquakes of the week from public data, so it needs no password.

![The example: a flow of five steps, and the table that it gives](../images/playground/share-example.webp)

To follow along, [import this text](#as-a-file) and save the flow under that name. You can also use one of your own flows.

```yaml
description: Lists the ten strongest earthquakes of the last seven days

connections:
  usgs:
    type: http
    config: { base: "https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/" }

steps:
  magnitude:
    type: flow.input-number
    config: { key: magnitude, default: 4.5, description: The smallest magnitude to list }

  download:
    type: http.get
    connection: usgs
    config: { path: 4.5_week.csv }

  earthquakes:
    type: dflib.read-csv
    in: download

  strongest:
    type: dflib.query
    in: earthquakes
    config: { where: "castAsDouble(mag) >= ${magnitude}", columns: "time, castAsDouble(mag) as magnitude, place", sort: magnitude desc, first: 10 }

  result:
    type: flow.collect
    in: strongest
    config: { name: strongest }
```

### 1. Download the Class

Open the flow, choose *Share*, then *Java* and *Download*:

![The same flow as a Java class](../images/playground/share-java.webp)

You get `StrongestEarthquakes.java`. Keep this name: Java requires a file to be named after its class.

### 2. Make a Folder for the Project

Put the class in `src/main/java`, and make an empty file `pom.xml`:

```
my-flow
├── pom.xml
└── src
    └── main
        └── java
            └── StrongestEarthquakes.java
```

### 3. Tell Maven What the Class Needs

Copy this into `pom.xml`:

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
    <modelVersion>4.0.0</modelVersion>

    <groupId>com.example</groupId>
    <artifactId>my-flow</artifactId>
    <version>1.0</version>

    <properties>
        <maven.compiler.release>25</maven.compiler.release>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
    </properties>

    <dependencies>
        <dependency>
            <groupId>com.noleme</groupId>
            <artifactId>noleme-flow-connect-module</artifactId>
            <version>0.10</version>
        </dependency>
        <dependency>
            <groupId>com.noleme</groupId>
            <artifactId>noleme-flow-connect-commons</artifactId>
            <version>0.10</version>
        </dependency>
        <dependency>
            <groupId>com.noleme</groupId>
            <artifactId>noleme-flow-connect-dflib</artifactId>
            <version>0.10</version>
        </dependency>
        <!-- Shows the logs -->
        <dependency>
            <groupId>org.slf4j</groupId>
            <artifactId>slf4j-simple</artifactId>
            <version>2.0.20</version>
        </dependency>
    </dependencies>
</project>
```

**Your own flow** may need other libraries. To find out which, look at the top of the class, for the lines that start with `import com.noleme.flow.connect.`. The word that comes next is the end of a library's name. Add one dependency for each different word.

| In the class | In `pom.xml` |
|---|---|
| `import com.noleme.flow.connect.dflib.step.DflibReadCsv` | `noleme-flow-connect-dflib` |
| `import com.noleme.flow.connect.s3.S3Store` | `noleme-flow-connect-s3` |
| `import com.noleme.flow.connect.jdbc.JdbcDatabase` | `noleme-flow-connect-jdbc` |

For a database, also add its driver, such as `org.postgresql:postgresql`, and `io.agroal:agroal-pool`.

### 4. Give It Its Secrets

The example has no secrets, so you can skip this step. In other flows, `new Secret("SHOP_PASSWORD")` reads the environment variable `FLOW_SECRET_SHOP_PASSWORD`. Set it in the terminal that you use for the next step:

```
export FLOW_SECRET_SHOP_PASSWORD='the password'     # macOS and Linux
$env:FLOW_SECRET_SHOP_PASSWORD = 'the password'     # Windows, in PowerShell
```

### 5. Run It

From the folder `my-flow`:

```
mvn compile exec:java "-Dexec.mainClass=StrongestEarthquakes"
```

The first time, Maven downloads the libraries. The results then appear among its messages:

```
strongest: ColumnDataFrame [{time:2026-12-27T21:29:19.461Z,magnitude:5.8,place:216 km SE of Lorengau, Papua New Guinea},…
```

You can also open the folder in an IDE, such as IntelliJ IDEA, and run `main` from there.

### 6. Make It Yours

The class has two methods:

* `main` opens the connections, and runs the flow once with the default values of its inputs. Change these values there, such as `new BigDecimal("4.5")`.
* `of` builds the flow, from its connections and its inputs. Call it from your own code, with the connections opened as in `main`:

```java
var results = StrongestEarthquakes.of(usgs, new BigDecimal("5.5"));
var output = Flow.createPipeline(results.strongest()).run();

for (var earthquake : output.get(results.strongest()))
    System.out.println(earthquake.get("magnitude") + " " + earthquake.get("place"));
```

### Steps in Comments

Some steps only exist in the playground, such as [charts](../15-playground-steps.md#charts). The class has them as comments, along with the steps that depend on them. The rest of the flow runs without them:

![The Java of a flow with a map and a chart, which are comments](../images/playground/share-comments.webp)

If your project needs what these steps do, you can either:

* write your own code that does the same. For a chart, take the table that it draws, and give it to the charting library of your choice;
* or, if a library has these steps or similar ones, add it to your project and import them.

The steps of [your own modules](modules.md#your-own-modules) aren't comments: add the JAR of the module to your project, as you do for the connectors.

A flow that only has steps like these, such as `invoices` in *Demo*, can't be written in Java.

### Good to Know

* The class is a copy: it doesn't change when you save the flow again.
* It has the addresses of the connections, including those of the workspace. Check them before you send it to someone.
* It runs the flow once. To run it regularly, use a scheduler such as `cron`.

### If Something Goes Wrong

| What you see | What to do |
|---|---|
| `package com.noleme.flow.connect.… does not exist` | add [the library of that import](#3-tell-maven-what-the-class-needs) to `pom.xml` |
| `release version 25 not supported` | Maven uses an older Java: set `JAVA_HOME` to Java 25 or later |
| `there is no secret SHOP_PASSWORD` | set `FLOW_SECRET_SHOP_PASSWORD` in the same terminal |
| `no driver here takes jdbc:…` | add the driver of the database to `pom.xml` |
| an error with `io/agroal/api` | add `io.agroal:agroal-pool` to `pom.xml` |
| *This flow can't be written in Java*, in *Share* | the window tells which step is the cause, and why |
