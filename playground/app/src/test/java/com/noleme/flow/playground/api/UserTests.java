package com.noleme.flow.playground.api;

import com.noleme.flow.playground.engine.Absent;
import com.noleme.flow.playground.engine.Conflict;
import com.noleme.flow.playground.engine.access.Grants;
import com.noleme.flow.playground.engine.access.Member;
import com.noleme.flow.playground.engine.access.People;
import com.noleme.flow.playground.engine.access.PeopleStore;
import com.noleme.flow.playground.engine.access.Person;
import com.noleme.flow.playground.engine.access.Role;
import com.noleme.flow.playground.engine.access.User;
import com.noleme.flow.playground.engine.access.key.ApiKeys;
import com.noleme.flow.playground.engine.access.key.InvalidLifetime;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** People, their roles and their keys. Who can use which endpoint is in {@code LoginTest}. */
abstract class UserTests extends RunningPlayground
{
    private final PeopleStore people = bean(PeopleStore.class);
    private final People everyone = bean(People.class);
    private final ApiKeys keys = bean(ApiKeys.class);

    @Test
    void anAdminGivesSomeoneARole()
    {
        var ann = new Person("https://" + UUID.randomUUID(), "ann", Optional.of("Ann"), Optional.empty(), Optional.of(Role.ADMIN));
        var bob = new Person(ann.issuer(), "bob", Optional.of("Bob"), Optional.empty(), Optional.of(Role.VIEWER));
        var id = this.everyone.idOf(bob);
        var team = this.workspace("");
        this.everyone.join(team, id, Role.OPERATOR);
        this.everyone.give(ann, id, Optional.of(Role.ADMIN));

        var told = this.everyone.users(ann).stream().filter(user -> user.id().equals(id)).findFirst().orElseThrow();
        assertEquals(Optional.of(Role.VIEWER), told.role());
        assertEquals(Optional.of("Ann ADMIN"), told.given().map(given -> given.by() + " " + given.role()));
        assertEquals(Map.of(team, Role.OPERATOR), told.workspaces());
        assertEquals(List.of("Ann"), this.everyone.users(ann).stream().filter(User::isYou).map(User::name).toList());
        assertTrue(this.everyone.grantsOf(bob).isAdmin());

        this.everyone.give(ann, id, Optional.empty());
        assertFalse(this.everyone.grantsOf(bob).isAdmin());
        assertEquals("You can't change your own role: ask another admin", assertThrows(Conflict.class, () -> this.everyone.give(ann, this.everyone.idOf(ann), Optional.empty())).getMessage());
        assertThrows(Absent.class, () -> this.everyone.give(ann, "nobody", Optional.of(Role.VIEWER)));
    }

    @Test
    void aKeyWorksForAWhile() throws Exception
    {
        var ann = new Person("https://" + UUID.randomUUID(), "ann", Optional.of("Ann"), Optional.empty(), Optional.of(Role.ADMIN));
        var bob = new Person(ann.issuer(), "bob", Optional.of("Bob"), Optional.empty(), Optional.empty());
        var made = this.keys.make(ann, "nightly", Role.OPERATOR, Optional.empty(), Duration.ofDays(30));
        assertTrue(made.text().matches("nflow_[\\w-]{43}"), "what tools look for in published code");
        assertEquals(Optional.empty(), made.key().usedAt());

        var bearer = this.keys.bearerOf(made.text()).orElseThrow();
        assertEquals("Ann", bearer.person().shownAs());
        assertEquals(new Grants(false, false, Optional.of(Role.OPERATOR), Map.of()), bearer.grants());
        var listed = this.keys.of(ann);
        assertEquals(List.of("nightly of Ann"), listed.stream().map(key -> key.name() + " of " + key.owner()).toList());
        assertTrue(listed.getFirst().usedAt().isPresent());
        assertTrue(this.keys.all().containsAll(listed));

        assertThrows(Absent.class, () -> this.keys.remove(made.key().id(), Optional.of(bob)), "it isn't theirs");
        this.keys.remove(made.key().id(), Optional.of(ann));
        assertEquals(Optional.empty(), this.keys.bearerOf(made.text()));

        var brief = this.keys.make(ann, "short", Role.VIEWER, Optional.of(this.workspace("")), Duration.ofMillis(1));
        Thread.sleep(5);
        assertEquals(Optional.empty(), this.keys.bearerOf(brief.text()));
        assertThrows(InvalidLifetime.class, () -> this.keys.make(ann, "long", Role.VIEWER, Optional.empty(), Duration.ofDays(366)));
    }

    /* What is about those who sign in isn't there without a login */
    @Test
    void nobodyHasAKeyWithoutALogin()
    {
        request().get("/api/users").then().statusCode(404).body("status.message", equalTo("The playground has no login"));
        request().body(Map.of("name", "one", "role", "ADMIN", "days", 1)).post("/api/keys").then().statusCode(404);
        request().header("X-API-Key", "nope").get("/api/me").then().statusCode(200).body("payload.id", nullValue()).body("payload.preferences", nullValue());
        request().body(Map.of("theme", "fjord", "isDark", true, "pageSize", 50)).put("/api/me/preferences").then().statusCode(404);
    }

    @Test
    void peopleHaveARoleInAWorkspace()
    {
        var issuer = "https://" + UUID.randomUUID();
        var ann = this.people.keep(new Person(issuer, "a", Optional.of("Ann 100% " + issuer), Optional.of("ANN@example.com"), Optional.empty()));
        var bob = this.people.keep(new Person(issuer, "b", Optional.empty(), Optional.empty(), Optional.empty()));
        assertEquals(ann, this.people.keep(new Person(issuer, "a", Optional.empty(), Optional.empty(), Optional.empty())), "the same person, whose name wasn't told");
        var team = this.workspace("");
        assertEquals(List.of(new Member(ann, "Ann 100% " + issuer, Optional.of("ANN@example.com"), Optional.empty())), this.people.find(team, "100% " + issuer.toUpperCase(), 5));
        assertEquals(List.of(), this.people.find(team, "100_ " + issuer, 5), "what is typed isn't a pattern");

        assertTrue(this.people.join(team, ann, Role.VIEWER));
        assertTrue(this.people.join(team, ann, Role.ADMIN));
        assertTrue(this.people.join(team, bob, Role.VIEWER));
        assertFalse(this.people.join(team, "nobody", Role.VIEWER));
        assertEquals(Map.of(team, Role.ADMIN), this.people.rolesOf(ann));
        assertEquals(List.of("Ann 100% " + issuer, "b"), this.people.members(team).stream().map(Member::name).toList());
        assertEquals(Optional.of(Role.ADMIN), this.people.find(team, issuer, 5).getFirst().role());

        this.people.leave(team, bob);
        assertEquals(Map.of(), this.people.rolesOf(bob));
        this.workspaces.delete(team);
        assertEquals(Map.of(), this.people.rolesOf(ann), "gone with the workspace");
    }
}
