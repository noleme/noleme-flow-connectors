package com.noleme.flow.connect.dflib;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PushbackReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

/**
 * The text of a CSV, which fails where DFLib 2.0.0-M7 would give wrong rows: it reads a row that is too short as one with
 * the next, and leaves what a longer one has too many in its last value.
 *
 * What isn't UTF-8 fails too, and the byte order mark that Excel writes is left out: it would be in the first column's name.
 */
final class CsvText extends Reader
{
    private final Reader in;
    private final char separator;
    private int line = 1;
    private int width = 0;

    /* The current row */
    private boolean blank = true;
    private int separators = 0;
    private boolean quoted = false;
    private boolean quotable = true;

    CsvText(InputStream in, char separator) throws IOException
    {
        var text = new PushbackReader(new InputStreamReader(in, StandardCharsets.UTF_8.newDecoder()));
        int first = text.read();
        if (first >= 0 && first != '\uFEFF')
            text.unread(first);

        this.in = text;
        this.separator = separator;
    }

    @Override
    public int read(char[] buffer, int offset, int length) throws IOException
    {
        int read = this.in.read(buffer, offset, length);
        for (int i = offset; i < offset + read; i++)
            this.check(buffer[i]);
        if (read < 0)
            this.endRow();

        return read;
    }

    private void check(char c) throws IOException
    {
        if (this.quoted)
        {
            /* A quote that is doubled ends the value here, then starts it again */
            this.quoted = c != '"';
            this.quotable = c == '"';
        }
        else if (c == '"' && this.quotable)
        {
            this.quoted = true;
            this.blank = false;
        }
        else if (c == '\n' || c == '\r')
            this.endRow();
        else
        {
            this.quotable = c == this.separator;
            this.blank = false;
            if (c == this.separator)
                this.separators++;
        }
        if (c == '\n')
            this.line++;
    }

    private void endRow() throws IOException
    {
        /* DFLib leaves out the blank lines */
        if (!this.blank)
        {
            int values = this.separators + 1;
            if (this.width == 0)
                this.width = values;
            if (this.width != values)
                throw new IOException("the CSV has " + values + " values on line " + this.line + ", and " + this.width + " on the first line");
        }
        this.blank = true;
        this.separators = 0;
        this.quotable = true;
    }

    @Override
    public void close() throws IOException
    {
        this.in.close();
    }
}
