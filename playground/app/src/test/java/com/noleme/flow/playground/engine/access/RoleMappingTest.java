package com.noleme.flow.playground.engine.access;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoleMappingTest
{
    private static final Optional<String> NO_EMAIL = Optional.empty();
    private static final List<String> NO_DEMO = List.of();

    @Test
    void givesTheHighestRole()
    {
        var mapping = new RoleMapping(Map.of(Role.ADMIN, List.of("data-admins", "ann@example.com"), Role.OPERATOR, List.of("on-call"), Role.VIEWER, List.of("*")));
        assertEquals(Optional.of(Role.ADMIN), mapping.roleOf(List.of("others", "data-admins"), NO_EMAIL));
        assertEquals(Optional.of(Role.ADMIN), mapping.roleOf(List.of(), Optional.of("Ann@example.com")));
        assertEquals(Optional.of(Role.OPERATOR), mapping.roleOf(List.of("on-call"), NO_EMAIL));
        assertEquals(Optional.of(Role.VIEWER), mapping.roleOf(List.of(), Optional.of("bob@example.com")));
        assertEquals(Optional.empty(), new RoleMapping(Map.of(Role.ADMIN, List.of("data-admins"))).roleOf(List.of("Data-Admins"), NO_EMAIL));
    }

    /* A provider can let people name their own groups */
    @Test
    void aGroupIsNotAnEmail()
    {
        assertEquals(Optional.empty(), new RoleMapping(Map.of(Role.ADMIN, List.of("ann@example.com"))).roleOf(List.of("ann@example.com"), NO_EMAIL));
    }

    @Test
    void aRoleIsForTheDefaultWorkspaceUnlessTheyWereGivenMore()
    {
        var viewer = Grants.of(Optional.of(Role.VIEWER), Map.of("team", Role.ADMIN), NO_DEMO);
        assertEquals(List.of(Optional.of(Role.VIEWER), Optional.of(Role.ADMIN), Optional.empty()), List.of(viewer.roleIn("default"), viewer.roleIn("team"), viewer.roleIn("other")));
        assertEquals(Optional.of(Role.ADMIN), Grants.of(Optional.of(Role.VIEWER), Map.of("default", Role.ADMIN), NO_DEMO).roleIn("default"));
        assertEquals(Optional.of(Role.ADMIN), Grants.of(Optional.of(Role.ADMIN), Map.of("team", Role.VIEWER), NO_DEMO).roleIn("team"));
        assertFalse(Grants.of(Optional.empty(), Map.of(), NO_DEMO).isAny());
    }

    @Test
    void everyoneRunsTheDemo()
    {
        var demos = List.of("demo");
        assertEquals(Optional.of(Role.OPERATOR), Grants.of(Optional.empty(), Map.of(), demos).roleIn("demo"));
        assertEquals(Optional.of(Role.OPERATOR), Grants.of(Optional.empty(), Map.of("demo", Role.VIEWER), demos).roleIn("demo"));
        assertEquals(Optional.of(Role.ADMIN), Grants.of(Optional.empty(), Map.of("demo", Role.ADMIN), demos).roleIn("demo"));
        assertEquals(Optional.empty(), Grants.of(Optional.empty(), Map.of(), demos).roleIn("default"));
    }

    /* The demo gives a role to everyone, and the account of the server pays for the assistant */
    @Test
    void theAssistantIsForThoseWhoWereGivenARole()
    {
        var demos = List.of("demo");
        assertFalse(Grants.of(Optional.empty(), Map.of(), demos).mayChat());
        assertTrue(Grants.of(Optional.of(Role.VIEWER), Map.of(), demos).mayChat());
        assertTrue(Grants.of(Optional.empty(), Map.of("team", Role.VIEWER), demos).mayChat());
        assertFalse(Grants.of(Optional.of(Role.CALLER), Map.of("team", Role.CALLER), demos).mayChat());
        assertTrue(Grants.of(Optional.of(Role.ADMIN), Map.of(), demos).mayChat());
    }

    @Test
    void aPartIsNeverMoreThanTheWhole()
    {
        var some = Grants.of(Optional.of(Role.VIEWER), Map.of("team", Role.ADMIN), NO_DEMO);
        assertEquals(new Grants(false, false, Optional.empty(), Map.of("default", Role.VIEWER, "team", Role.OPERATOR)), some.within(Role.OPERATOR, Optional.empty()));
        assertEquals(new Grants(false, false, Optional.empty(), Map.of("default", Role.VIEWER)), some.within(Role.ADMIN, Optional.of("default")));
        assertFalse(some.within(Role.ADMIN, Optional.of("other")).isAny());

        var admin = Grants.of(Optional.of(Role.ADMIN), Map.of(), NO_DEMO);
        assertEquals(new Grants(false, false, Optional.of(Role.ADMIN), Map.of()), admin.within(Role.ADMIN, Optional.empty()), "it doesn't give others their roles");
        assertEquals(new Grants(false, false, Optional.empty(), Map.of("team", Role.VIEWER)), admin.within(Role.VIEWER, Optional.of("team")));
    }
}
