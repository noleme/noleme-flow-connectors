package com.noleme.flow.playground.api;

import com.noleme.flow.playground.api.access.Access;
import com.noleme.flow.playground.engine.Absent;
import com.noleme.flow.playground.engine.Conflict;
import com.noleme.flow.playground.engine.chat.Chats;
import com.noleme.flow.playground.engine.chat.Reply;
import com.noleme.flow.playground.engine.chat.Said;
import io.smallrye.mutiny.Multi;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;

import java.util.Objects;
import java.util.Optional;

@Path("api/chats")
public class ChatResource
{
    private final Chats chats;
    private final Access access;

    public record Opened(String id) {}

    /**
     * @param workspace the one of the page
     * @param flow the id of the one that the page shows
     */
    public record Message(String text, String workspace, Optional<String> flow) {}

    public record Replied(Reply reply) {}

    ChatResource(Chats chats, Access access)
    {
        this.chats = chats;
        this.access = access;
    }

    @POST
    public Answer<Opened> open()
    {
        return Answer.of(new Opened(this.chats.open(this.access.chatting())));
    }

    /** All that was said in it, then what comes until the answer is over: a line for each thing said. */
    @GET
    @Path("{id}/messages")
    @Produces("application/x-ndjson")
    public Multi<Said> follow(String id)
    {
        return this.chats.follow(this.access.chatting(), id).orElseThrow(Absent::new);
    }

    /** The answer, a line for each thing said as it comes. It goes on when the request is closed. */
    @POST
    @Path("{id}/messages")
    @Produces("application/x-ndjson")
    public Multi<Said> say(String id, Message message)
    {
        var place = message.flow().map(flow -> "the flow " + flow + ", in ").orElse("") + "the workspace " + message.workspace();
        return this.chats.say(this.access.chatting(), id, place, Objects.requireNonNullElse(message.text(), "")).orElseThrow(Absent::new);
    }

    /** Stops it, if there is one. */
    @DELETE
    @Path("{id}/answer")
    public void stop(String id) throws InterruptedException
    {
        this.chats.stop(this.access.chatting(), id);
    }

    @PUT
    @Path("{id}/asks/{ask}")
    public Answer<Void> reply(String id, String ask, Replied replied)
    {
        if (replied.reply() == null || !this.chats.reply(this.access.chatting(), id, ask, replied.reply()))
            throw new Conflict("The assistant doesn't wait for this any more");
        return Answer.of(null);
    }
}
