package com.noleme.flow.playground.engine.chat;

import com.noleme.flow.playground.TestProperties;
import com.noleme.flow.playground.engine.access.Person;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatsTest
{
    /* The first answer of a JVM takes a second on a slow machine */
    private static final ChatProperties PROPERTIES = TestProperties.of(ChatProperties.class, Map.of("playground.chat.idle-timeout", "2S"));

    @Test
    void aChatExpiresWithWhatTheAssistantRemembersOfIt() throws Exception
    {
        var remembered = new AtomicReference<WeakReference<Object>>();
        var chats = new Chats(_ -> {
            var memory = new Object();
            remembered.set(new WeakReference<>(memory));
            return (_, page) -> page.accept(new Said.Text("I know " + memory.hashCode()));
        }, PROPERTIES);
        var chat = chats.open(Person.ANYONE);
        assertEquals(1, said(chats, chat, "Hello").size());
        assertTrue(chats.follow(Person.ANYONE, chat).isPresent());

        until(() -> {
            System.gc();
            return remembered.get().get() == null;
        });
        assertTrue(chats.follow(Person.ANYONE, chat).isEmpty());
        assertTrue(chats.say(Person.ANYONE, chat, "a page", "Hello").isEmpty());
    }

    @Test
    void aChatThatIsUsedStays() throws Exception
    {
        var chats = new Chats(_ -> (question, page) -> page.accept(new Said.Text(question)), PROPERTIES);
        var chat = chats.open(Person.ANYONE);
        /* For longer than it's kept */
        for (int i = 0; i < 12; i++)
        {
            assertEquals(List.of(new Said.Text("<page>a page</page>\nHello")), said(chats, chat, "Hello"));
            Thread.sleep(200);
        }
    }

    private static List<Said> said(Chats chats, String chat, String text)
    {
        return chats.say(Person.ANYONE, chat, "a page", text).orElseThrow().collect().asList().await().atMost(Duration.ofSeconds(5));
    }

    private static void until(BooleanSupplier isSo) throws InterruptedException
    {
        for (int i = 0; i < 100 && !isSo.getAsBoolean(); i++)
            Thread.sleep(50);
        assertTrue(isSo.getAsBoolean());
    }
}
