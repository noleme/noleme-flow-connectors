# Archives

`noleme-flow-connect-archive` streams the files of a tar or a zip, as the archive is read.
It relies on [commons-compress](https://commons.apache.org/proper/commons-compress/).

```xml
<dependency>
    <groupId>com.noleme</groupId>
    <artifactId>noleme-flow-connect-archive</artifactId>
    <version>0.10</version>
</dependency>
```

## Steps

| step | from → to | |
|---|---|---|
| `FlowArchive.untar(maxSize)` | `InputStream → Generator<ArchivedFile>` | |
| `FlowArchive.unzip(maxSize)` | `InputStream → Generator<ArchivedFile>` | |

An `ArchivedFile` is a name and a content, held in memory.
`maxSize` is the size in bytes above which a file is refused: an archive of a few kilobytes can very well expand to gigabytes.

An archive doesn't have to be on the disk, it can be downloaded and read on the fly:

```java
static Recipient<Map<String, Long>> zipOverHttp(HttpClient client, URI archive)
{
    return Flow.from(() -> archive)
        .open(FlowHttp.get(client))
        .stream(FlowArchive.unzip(MAX_SIZE)).setMaxParallelism(4)
        .interruptIf(file -> !file.name().endsWith(".json"))
        .pipe(ArchivedFile::content)
        .pipe(FlowJson.parseBytes(Order[].class))
        .pipe(orders -> CommonsSamples.totals(List.of(orders)))
        .accumulate(CommonsSamples::merge)
        .collect()
    ;
}
```

For a `.tar.gz`, `FlowGzip.decompress()` from the [commons](/doc/02-commons.md) comes first:

```java
static Node tarToBucket(Path archive, S3Client s3)
{
    var files = Flow.from(() -> archive)
        .open(Files::newInputStream)
        .open(FlowGzip.decompress())
        .stream(FlowArchive.untar(MAX_SIZE)).setMaxParallelism(4)
    ;
    return files
        .pipe(ArchivedFile::content)
        .join(files.pipe(file -> new S3Location("unpacked", file.name())), FlowS3.write(s3))
    ;
}
```

A few things to know about what comes out of an archive:

* directories are left out
* links are left out of a tar, with a warning in the log ; in a zip nothing tells them apart, and they come out as files that contain a path
* names are given as they are, without the `./` that some tools put in front of them

> 🚨 A name can very well be `../../etc/passwd`. When writing to a disk, use `FlowFile.within(directory)` or the `FilesSaveAll` slice, both refuse it.

There is no support for creating archives, nor for 7z.

## Slices

| slice | from → to | |
|---|---|---|
| `ArchiveOpenFiles(files, maxParallelism)` | `InputStream → Contents` | the files of an archive, ready for the slices that write or read them |
| `ArchiveUnzip(maxSize, atOnce)`, `ArchiveUntar(maxSize, atOnce)` | `InputStream → Contents` | the same, for a single format |

```java
static Node unpack(Path archive, S3Client s3)
{
    return Flow.from(() -> archive)
        .open(Files::newInputStream)
        .open(FlowGzip.decompress())
        .pipe(new ArchiveOpenFiles(FlowArchive.untar(100 * 1024 * 1024), 4))
        .pipe(new S3SaveObjects(s3, S3Location.of("s3://unpacked")))
    ;
}
```

## In a File

The module of [flow files](13-flow-files.md) is [`archive`](16-all-steps.md#archive), with the last two slices. This flow unpacks an archive whose name is given to each run:

```yaml
connections:
  folder: { type: files, config: { path: /data/archives } }

steps:
  name:     { type: flow.input-string, config: { key: archive, example: orders-2026.tar.gz } }
  archive:  { type: files.read, in: name }
  tar:      { type: commons.gunzip, in: archive }
  files:    { type: archive.untar, in: tar, config: { maxSize: 10000000 } }
  unpacked: { type: files.save, in: [files.name, files.content], config: { into: unpacked } }
  result:   { type: flow.collect-all, in: unpacked, config: { name: files } }
```

A zip needs no `commons.gunzip`: `archive.unzip` reads it as it is.

## What Can Go Wrong

| | |
|---|---|
| an archive is cut | the run fails, after the files that could be read |
| a tar doesn't have the empty blocks that should end it, as with a few old tools | the run fails, nothing tells it from one that was cut |
| a file is corrupt in a zip | the run fails before that file is given |
| a file is corrupt in a `.tar.gz` | the run fails once the archive was read to its end, as this is where gzip has its checksum ; the files that came before have been given already |
| a file is corrupt in a tar that isn't compressed | nothing can tell, the format has no checksum for contents |
| a file is larger than `maxSize` | the run fails, and names the file |
| a zip is encrypted, or was made with LZMA | the run fails, and says so |
