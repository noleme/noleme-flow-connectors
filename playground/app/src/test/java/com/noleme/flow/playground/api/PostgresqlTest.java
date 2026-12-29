package com.noleme.flow.playground.api;

import com.noleme.flow.playground.storage.Database;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;

@QuarkusTest
@TestProfile(PostgresqlTest.OnPostgresql.class)
public class PostgresqlTest
{
    @Inject Database database;
    @TestHTTPResource(value = "/health/ready", management = true) URI ready;

    @Test
    void keepsItsDataWhereItIsTold()
    {
        assertEquals(Database.Kind.POSTGRESQL, this.database.kind());
    }

    /** The other database isn't used: it doesn't count. */
    @Test
    void isReady()
    {
        given().get(this.ready).then().statusCode(200).body("status", equalTo("UP"));
    }

    @Nested class OfFlows extends FlowTests {}
    @Nested class OfRuns extends RunTests {}
    @Nested class OfTheScheduler extends SchedulerTests {}
    @Nested class OfSchedules extends ScheduleTests {}
    @Nested class OfCalls extends CallTests {}
    @Nested class OfWorkspaces extends WorkspaceTests {}
    @Nested class OfUsers extends UserTests {}
    @Nested class OfSamples extends SampleTests {}

    public static final class OnPostgresql implements QuarkusTestProfile
    {
        @Override
        public List<TestResourceEntry> testResources()
        {
            return List.of(new TestResourceEntry(Server.class));
        }
    }

    public static final class Server implements QuarkusTestResourceLifecycleManager
    {
        private EmbeddedPostgres server;

        @Override
        public Map<String, String> start()
        {
            try {
                this.server = EmbeddedPostgres.start();
            }
            catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return Map.of(
                "playground.database", "postgresql",
                "quarkus.datasource.postgresql.jdbc.url", this.server.getJdbcUrl("postgres", "postgres"),
                "quarkus.datasource.postgresql.username", "postgres",
                "quarkus.datasource.postgresql.password", "postgres"
            );
        }

        @Override
        public void stop()
        {
            try {
                this.server.close();
            }
            catch (IOException _) {
                /* It was stopping */
            }
        }
    }
}
