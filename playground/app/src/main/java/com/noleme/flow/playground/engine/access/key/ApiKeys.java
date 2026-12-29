package com.noleme.flow.playground.engine.access.key;

import com.noleme.flow.playground.engine.Absent;
import com.noleme.flow.playground.engine.InvalidName;
import com.noleme.flow.playground.engine.access.Grants;
import com.noleme.flow.playground.engine.access.People;
import com.noleme.flow.playground.engine.access.Person;
import com.noleme.flow.playground.engine.access.Role;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * The API keys of those who signed in. Only the hash of a key is kept: whoever loses one makes another.
 */
public final class ApiKeys
{
    private final ApiKeyStore store;
    private final People people;
    private final Duration longest;

    /** For those who look for keys that were published by mistake to know what it is. */
    public static final String PREFIX = "nflow_";
    private static final int RANDOM_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();

    /** @param text the key itself, which nobody can be told again */
    public record Made(ApiKey key, String text) {}
    /** Who a key acts for, and what it may do. */
    public record Bearer(Person person, Grants grants) {}

    /** @param longest how long a key can work, at most */
    public ApiKeys(ApiKeyStore store, People people, Duration longest)
    {
        this.store = store;
        this.people = people;
        this.longest = longest;
    }

    public Duration longest()
    {
        return this.longest;
    }

    /**
     * @param role the highest one that it has, wherever its owner has it
     * @param workspace the only one that it's for, if it isn't for all those of its owner
     * @throws InvalidName if it can't have that name
     * @throws InvalidLifetime if it would work for too long, or not at all
     */
    public Made make(Person owner, String name, Role role, Optional<String> workspace, Duration lifetime)
    {
        InvalidName.checked(name);
        if (!lifetime.isPositive() || lifetime.compareTo(this.longest) > 0)
            throw new InvalidLifetime(this.longest);
        var bytes = new byte[RANDOM_BYTES];
        RANDOM.nextBytes(bytes);
        var text = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        return new Made(this.store.create(hash(text), this.people.idOf(owner), name, role, workspace, lifetime), text);
    }

    /** Those of someone, the last one first. */
    public List<ApiKey> of(Person owner)
    {
        return this.store.of(this.people.idOf(owner));
    }

    /** Those of everyone, the last one first. */
    public List<ApiKey> all()
    {
        return this.store.all();
    }

    /**
     * It stops working at once.
     *
     * @param owner whose it has to be, if it can't be anyone's
     * @throws Absent if there is none, or if it's someone else's
     */
    public void remove(String id, Optional<Person> owner)
    {
        if (!this.store.delete(id, owner.map(this.people::idOf)))
            throw new Absent("There is no such key");
    }

    /** Empty if it's no key, or doesn't work any more. */
    public Optional<Bearer> bearerOf(String text)
    {
        return this.store.use(hash(text)).map(used -> new Bearer(used.owner(), this.people.grantsOf(used.ownerId(), used.owner().role()).within(used.role(), used.workspace())));
    }

    private static String hash(String text)
    {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        }
        catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
