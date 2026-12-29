package com.noleme.flow.playground.engine.chat;

import com.noleme.flow.playground.engine.Conflict;
import com.noleme.flow.playground.engine.access.Person;
import com.noleme.flow.playground.engine.chat.assistant.Conversation;
import io.smallrye.mutiny.subscription.MultiEmitter;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * What was said in a chat, and the pages that follow it. An answer doesn't need a page: one that comes later gets all of it.
 * <p>
 * The assistant, the pages and the calls that wait use it from their own threads. A call that waited goes on outside its lock.
 */
final class Chat
{
    private final String pass;
    private final Conversation conversation;
    /* An ask is only there while it waits */
    private final List<Said> said = new ArrayList<>();
    private final List<MultiEmitter<? super Said>> pages = new ArrayList<>();
    /* By the id of their Said.Ask */
    private final Map<String, CompletableFuture<Reply>> waiting = new HashMap<>();
    /* As they were when they last said something: their role may have changed since they opened it */
    private Person person;
    private Optional<Thread> answering = Optional.empty();
    private boolean isStopped;
    /* No call waits any more */
    private boolean isTrusted;

    /** @param pass that of its assistant */
    Chat(Person person, String pass, Conversation conversation)
    {
        this.person = person;
        this.pass = pass;
        this.conversation = conversation;
    }

    Conversation conversation()
    {
        return this.conversation;
    }

    String pass()
    {
        return this.pass;
    }

    synchronized Person person()
    {
        return this.person;
    }

    /**
     * @param answering what gives the answer, for {@link #stop}
     * @return where the answer starts, for {@link #follow}
     * @throws Conflict if there is another answer to give first
     */
    synchronized int begin(Person person, String text, Thread answering)
    {
        if (this.answering.isPresent())
            throw new Conflict("The assistant is still answering in this chat");
        this.person = person;
        this.answering = Optional.of(answering);
        this.isStopped = false;
        this.said.add(new Said.Mine(text));
        return this.said.size();
    }

    /** Gives a page what was said from there on, then what comes, until the answer is over. */
    void follow(int from, MultiEmitter<? super Said> page)
    {
        var isOver = !this.join(from, page);
        page.onTermination(() -> this.leave(page));
        if (isOver)
            page.complete();
    }

    /** @return false if the answer is over, and nothing more comes */
    private synchronized boolean join(int from, MultiEmitter<? super Said> page)
    {
        this.said.subList(from, this.said.size()).forEach(page::emit);
        if (this.answering.isEmpty())
            return false;
        this.pages.add(page);
        return true;
    }

    private synchronized void leave(MultiEmitter<? super Said> page)
    {
        this.pages.remove(page);
    }

    /** What comes once it's stopped is left out. */
    synchronized void tell(Said one)
    {
        if (this.answering.isEmpty() || this.isStopped)
            return;
        /* A text comes a few characters at a time */
        if (one instanceof Said.Text(var more) && this.said.getLast() instanceof Said.Text(var text))
            this.said.set(this.said.size() - 1, new Said.Text(text + more));
        else
            this.said.add(one);
        /* One that is gone leaves meanwhile */
        List.copyOf(this.pages).forEach(page -> page.emit(one));
    }

    /** @return the reply, once someone gives it. No if the answer ends before that */
    synchronized CompletableFuture<Reply> ask(String tool, JsonNode arguments)
    {
        if (this.answering.isEmpty() || this.isStopped)
            return CompletableFuture.completedFuture(Reply.NO);
        if (this.isTrusted)
            return CompletableFuture.completedFuture(Reply.ALWAYS);
        var ask = new Said.Ask(UUID.randomUUID().toString(), tool, arguments);
        var reply = new CompletableFuture<Reply>();
        this.waiting.put(ask.id(), reply);
        this.tell(ask);
        return reply;
    }

    /** @return false if nothing waits for it, or not any more */
    boolean reply(String ask, Reply reply)
    {
        return this.take(ask, reply).map(asked -> asked.complete(reply)).orElse(false);
    }

    private synchronized Optional<CompletableFuture<Reply>> take(String ask, Reply reply)
    {
        var asked = Optional.ofNullable(this.waiting.remove(ask));
        this.isTrusted |= asked.isPresent() && reply == Reply.ALWAYS;
        this.said.removeIf(one -> one instanceof Said.Ask(var id, _, _) && id.equals(ask));
        return asked;
    }

    /** @return what was giving the answer, and may take a moment to end */
    Optional<Thread> stop()
    {
        var stopped = this.silence();
        this.refuseAll();
        stopped.ifPresent(Thread::interrupt);
        return stopped;
    }

    private synchronized Optional<Thread> silence()
    {
        this.isStopped = true;
        return this.answering;
    }

    /** The answer is over. */
    void end()
    {
        var left = this.close();
        this.refuseAll();
        left.forEach(MultiEmitter::complete);
    }

    /** @return the pages that still follow it */
    private synchronized List<MultiEmitter<? super Said>> close()
    {
        this.answering = Optional.empty();
        return List.copyOf(this.pages);
    }

    /* A reply lets a call go on in the same thread: never while the chat is locked */
    private void refuseAll()
    {
        this.takeAll().forEach(asked -> asked.complete(Reply.NO));
    }

    private synchronized List<CompletableFuture<Reply>> takeAll()
    {
        var left = List.copyOf(this.waiting.values());
        this.waiting.clear();
        this.said.removeIf(Said.Ask.class::isInstance);
        return left;
    }
}
