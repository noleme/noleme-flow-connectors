package com.noleme.flow.connect.crawl;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * What the robots.txt of a site asks of one crawler.
 *
 * @param pause how long to wait between two pages, if it tells
 */
record Robots(List<Rule> rules, Optional<Duration> pause)
{
    /** A site that asks for nothing. */
    public static final Robots NONE = new Robots(List.of(), Optional.empty());

    /** @param path where {@code *} is anything, and a last {@code $} the end */
    record Rule(String path, boolean isAllowed)
    {
        /** In one pass, whatever the site writes: a regular expression could take forever. */
        private boolean isFor(String asked)
        {
            boolean isWhole = this.path.endsWith("$");
            var parts = (isWhole ? this.path.substring(0, this.path.length() - 1) : this.path).split("\\*", -1);
            if (!asked.startsWith(parts[0]))
                return false;
            int at = parts[0].length();
            for (int i = 1; i < parts.length; i++)
            {
                int found = isWhole && i == parts.length - 1 ? asked.length() - parts[i].length() : asked.indexOf(parts[i], at);
                if (found < at || !asked.startsWith(parts[i], found))
                    return false;
                at = found + parts[i].length();
            }
            return !isWhole || at == asked.length();
        }
    }

    private record Group(List<String> agents, List<Rule> rules, List<Duration> pauses) {}

    /** What can't be read is left out, as in a page that is there instead of the file. */
    public static Robots of(String text, String agent)
    {
        List<Group> groups = new ArrayList<>();
        boolean isNaming = false;
        for (var line : text.lines().map(line -> line.replaceFirst("#.*", "").strip()).toList())
        {
            var parts = line.split(":", 2);
            var value = parts.length == 2 ? parts[1].strip() : "";
            switch (parts[0].strip().toLowerCase(Locale.ROOT)) {
                case "user-agent" -> {
                    if (!isNaming)
                        groups.add(new Group(new ArrayList<>(), new ArrayList<>(), new ArrayList<>()));
                    groups.getLast().agents().add(value.toLowerCase(Locale.ROOT));
                    isNaming = true;
                }
                case "allow", "disallow" -> {
                    if (!groups.isEmpty() && !value.isEmpty())
                        groups.getLast().rules().add(new Rule(value, parts[0].strip().equalsIgnoreCase("allow")));
                    isNaming = false;
                }
                case "crawl-delay" -> {
                    if (!groups.isEmpty() && value.matches("\\d{1,4}(\\.\\d{1,3})?"))
                        groups.getLast().pauses().add(Duration.ofMillis(Math.round(Double.parseDouble(value) * 1000)));
                    isNaming = false;
                }
                default -> { }
            }
        }
        var mine = groups.stream().filter(group -> group.agents().contains(agent.toLowerCase(Locale.ROOT))).toList();
        var asked = mine.isEmpty() ? groups.stream().filter(group -> group.agents().contains("*")).toList() : mine;
        return new Robots(
            asked.stream().flatMap(group -> group.rules().stream()).toList(),
            asked.stream().flatMap(group -> group.pauses().stream()).max(Comparator.naturalOrder())
        );
    }

    /** @param path with its query, if any */
    public boolean allows(String path)
    {
        return this.rules.stream()
            .filter(rule -> rule.isFor(path))
            /* The longest rule is the one that counts */
            .max(Comparator.<Rule>comparingInt(rule -> rule.path().length()).thenComparing(Rule::isAllowed))
            .map(Rule::isAllowed)
            .orElse(true)
        ;
    }
}
