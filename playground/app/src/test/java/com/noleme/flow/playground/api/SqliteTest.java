package com.noleme.flow.playground.api;

import com.noleme.flow.playground.storage.Database;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@QuarkusTest
class SqliteTest
{
    @Inject Database database;

    @Test
    void keepsItsDataWhereItIsTold()
    {
        assertEquals(Database.Kind.SQLITE, this.database.kind());
    }

    @Nested class OfFlows extends FlowTests {}
    @Nested class OfRuns extends RunTests {}
    @Nested class OfTheScheduler extends SchedulerTests {}
    @Nested class OfSchedules extends ScheduleTests {}
    @Nested class OfCalls extends CallTests {}
    @Nested class OfWorkspaces extends WorkspaceTests {}
    @Nested class OfUsers extends UserTests {}
    @Nested class OfSamples extends SampleTests {}
}
