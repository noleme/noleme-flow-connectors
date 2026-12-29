# Migrating from 0.10

Slices have the name of their connector in front of theirs, so that two connectors can have the same one:

| 0.10 | |
|---|---|
| `OpenArchive` | `ArchiveOpenFiles` |
| `SkipDone` | `CommonsSkipDone` |
| `WriteWindows` | `CommonsWriteWindows` |
| `OneDataFrame` | `DflibOneDataFrame` |
| `OpenFiles` | `FilesOpenAll` |
| `SaveFiles` | `FilesSaveAll` |
| `WriteLines` | `FilesWriteLines` |
| `QueryEach` | `JdbcQueryEach` |
| `ReadTopic` | `KafkaReadTopic` |
| `MoveObjects` | `S3MoveObjects` |
| `OpenObjects` | `S3OpenObjects` |
| `SaveObjects` | `S3SaveObjects` |
| `WriteLinesToObject` | `S3WriteLinesToObject` |
| `OneTable` | `TablesawOneTable` |

Their packages and the parameters of their constructors are the same.

For Kafka, a reader takes its settings instead of a duration:

| 0.10 | |
|---|---|
| `FlowKafka.connect(settings, idleAfter)` | `FlowKafka.connect(settings, KafkaProperties.of(idleAfter))` |
| `FlowKafka.share(settings, idleAfter, topics...)` | `FlowKafka.share(settings, KafkaProperties.of(idleAfter), topics...)` |
| `new KafkaReader(consumer, idleAfter)` | `new KafkaReader(consumer, KafkaProperties.of(idleAfter))` |

The compiler finds all of these, as the former names don't exist.

Two of them behave differently:

* `KafkaReadTopic` ends a window of a quiet topic once its time is over, rather than when the next record comes. With `FlowKafka.read`, this is up to you: see [`withClock`](04-kafka.md#time-and-joins).
* `FlowHttp.get` and `getBytes` fail if there is no answer within 2 minutes, rather than wait forever. For large downloads, see [how to raise it](02-commons.md#http).
