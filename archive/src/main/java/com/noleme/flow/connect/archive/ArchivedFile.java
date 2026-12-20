package com.noleme.flow.connect.archive;

/**
 * A file of an archive.
 *
 * @param name with its directories, as the archive tells it, without the {@code ./} that some start with. It may lead anywhere:
 *             {@code FlowFile.within} makes a path of it
 */
public record ArchivedFile(String name, byte[] content) {}
