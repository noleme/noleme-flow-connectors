package com.noleme.flow.playground.sample.demo;

final class Html
{
    private Html() {}

    /** Anyone can write what the page shows, and the page is on the same site as the playground. */
    static String escaped(String text)
    {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
