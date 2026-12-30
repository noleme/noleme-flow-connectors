package com.noleme.flow.playground.sample.demo;

import jakarta.inject.Singleton;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** What flows sent to the demo. It is only in memory, and there is never much of it: anyone who reaches the playground can send some. */
@Singleton
class Received
{
    /* The latest one first */
    private final Deque<Message> messages = new ArrayDeque<>();
    /* By SKU: one for each product of the partner at most */
    private final Map<String, Offer> offers = new TreeMap<>();

    private static final int MOST_MESSAGES = 100;

    synchronized void say(String channel, String text)
    {
        this.messages.addFirst(new Message(channel, text, now()));
        if (this.messages.size() > MOST_MESSAGES)
            this.messages.removeLast();
    }

    synchronized void offer(Product product, long price)
    {
        this.offers.put(product.sku(), new Offer(product, price, now()));
    }

    synchronized List<Message> messages()
    {
        return List.copyOf(this.messages);
    }

    synchronized Collection<Offer> offers()
    {
        return List.copyOf(this.offers.values());
    }

    private static Instant now()
    {
        return Instant.now().truncatedTo(ChronoUnit.SECONDS);
    }

    record Message(String channel, String text, Instant at) {}
    record Offer(Product product, long price, Instant at) {}
}
