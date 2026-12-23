package ai.mindconnect.agent.quarkus.admin.app;

import io.quarkus.test.junit.QuarkusTestProfile;

import java.util.List;

/** The application on Postgres persistence, in a database of its own ({@link FreshPostgresDatabase}). */
public class PostgresDatabaseProfile implements QuarkusTestProfile {

    @Override
    public List<TestResourceEntry> testResources() {
        return List.of(new TestResourceEntry(FreshPostgresDatabase.class));
    }
}
