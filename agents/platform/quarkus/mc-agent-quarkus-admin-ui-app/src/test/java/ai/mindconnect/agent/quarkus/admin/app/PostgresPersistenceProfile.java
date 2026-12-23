package ai.mindconnect.agent.quarkus.admin.app;

import io.quarkus.test.junit.QuarkusTestProfile;

import java.util.List;

/** The application on Postgres persistence, in a schema of its own ({@link FreshPostgresSchema}). */
public class PostgresPersistenceProfile implements QuarkusTestProfile {

    @Override
    public List<TestResourceEntry> testResources() {
        return List.of(new TestResourceEntry(FreshPostgresSchema.class));
    }
}
