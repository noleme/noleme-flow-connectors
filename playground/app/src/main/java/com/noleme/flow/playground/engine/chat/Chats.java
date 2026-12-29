package com.noleme.flow.playground.engine.chat;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Scheduler;
import com.noleme.flow.playground.engine.Conflict;
import com.noleme.flow.playground.engine.access.Person;
import com.noleme.flow.playground.engine.chat.assistant.Assistant;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * The chats with the assistant. What changes or runs something waits for the person who has the chat open: what an assistant reads,
 * such as the page of a site that a flow keeps, may tell it to do what nobody asked for.
 * <p>
 * A chat is there for whoever opened it, and for nobody else. The assistant may do in it what they may do.
 * <p>
 * They are only in memory, where they expire. There is no limit to their number: the cache would keep those that were used the most, and drop
 * one that just began.
 */
public final class Chats
{
    private final Assistant assistant;
    private final ChatProperties properties;
    private final Cache<String, Chat> chats;

    /* What an answer that is stopped has to end, before the next question */
    private static final Duration STOPPING = Duration.ofSeconds(5);
    private static final Logger logger = LoggerFactory.getLogger(Chats.class);

    public Chats(Assistant assistant, ChatProperties properties)
    {
        this.assistant = assistant;
        this.properties = properties;
        this.chats = Caffeine.newBuilder().expireAfterAccess(properties.idleTimeout()).scheduler(Scheduler.systemScheduler()).build();
    }

    /** @return the id of a new one */
    public String open(Person who)
    {
        var id = UUID.randomUUID().toString();
        var pass = id + ":" + UUID.randomUUID();
        this.chats.put(id, new Chat(who, pass, this.assistant.begin(pass)));
        return id;
    }

    /**
     * @param page what the person has in front of them
     * @return the answer. It goes on if nobody listens any more: {@link #follow} gives it again. Empty if there is no such chat
     * @throws Conflict if the chat has another answer to give first
     */
    public Optional<Multi<Said>> say(Person who, String id, String page, String text)
    {
        return this.find(who, id).map(chat -> {
            var question = "<page>" + page + "</page>\n" + text;
            var answering = Thread.ofVirtual().unstarted(() -> this.answer(chat, question));
            int start = chat.begin(who, text, answering);
            answering.start();
            Thread.startVirtualThread(() -> this.limit(chat, answering));
            return Multi.createFrom().emitter(listener -> chat.follow(start, listener));
        });
    }

    /** @return all that was said, then what comes until the answer is over. Empty if there is no such chat */
    public Optional<Multi<Said>> follow(Person who, String id)
    {
        return this.find(who, id).map(chat -> Multi.createFrom().emitter(listener -> chat.follow(0, listener)));
    }

    /** Stops the answer that is being given, if any. */
    public void stop(Person who, String id) throws InterruptedException
    {
        var answering = this.find(who, id).flatMap(Chat::stop);
        if (answering.isPresent())
            answering.get().join(STOPPING);
    }

    /** @return who an assistant works for, by its pass. Empty for one that opens nothing */
    public Optional<Person> personOf(String pass)
    {
        return this.passed(pass).map(Chat::person);
    }

    /**
     * Asks whoever has the chat open.
     *
     * @param pass that of the assistant
     * @return whether the call may go on. Not if the answer ends before they tell
     */
    public Uni<Boolean> ask(String pass, String tool, JsonNode arguments)
    {
        return this.passed(pass)
            .map(chat -> Uni.createFrom().completionStage(chat.ask(tool, arguments)).map(reply -> reply != Reply.NO))
            .orElseGet(() -> Uni.createFrom().item(false))
        ;
    }

    /** @return false if nothing waits for it, or not any more */
    public boolean reply(Person who, String id, String ask, Reply reply)
    {
        return this.find(who, id).filter(chat -> chat.reply(ask, reply)).isPresent();
    }

    private Optional<Chat> find(Person who, String id)
    {
        return Optional.ofNullable(this.chats.getIfPresent(id)).filter(chat -> chat.person().is(who));
    }

    private Optional<Chat> passed(String pass)
    {
        return Optional.ofNullable(this.chats.getIfPresent(pass.split(":")[0]))
            .filter(chat -> MessageDigest.isEqual(chat.pass().getBytes(StandardCharsets.UTF_8), pass.getBytes(StandardCharsets.UTF_8)));
    }

    private void answer(Chat chat, String question)
    {
        try {
            chat.conversation().answer(question, chat::tell);
        }
        catch (InterruptedException _) {
            /* It was stopped */
        }
        catch (Exception e) {
            logger.warn("The assistant can't answer", e);
            chat.tell(new Said.Failed("The assistant can't answer: " + e.getMessage()));
        }
        finally {
            chat.end();
        }
    }

    private void limit(Chat chat, Thread answering)
    {
        try {
            if (answering.join(this.properties.timeout()))
                return;
            chat.tell(new Said.Failed("The answer was stopped after " + this.properties.timeout().toMinutes() + " minutes"));
            chat.stop();
        }
        catch (InterruptedException _) {
            Thread.currentThread().interrupt();
        }
    }
}
