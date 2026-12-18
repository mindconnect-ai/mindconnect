package ai.mindconnect.agent.session.adapter.pg;

import java.sql.Connection;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.port.in.AccessFilterSupplier;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.jdbc.Sql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Against a real Postgres, or skipped:
 * {@code podman run -d -p 5433:5432 -e POSTGRES_PASSWORD=test pgvector/pgvector:pg17-trixie}
 */
class PgSessionRepositoryTest {

    private static final Session SESSION = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(),
            AgentDefinition.of("helper", "small")
                    .withDescription("Helps.")
                    .withInstructions("You help.")
                    .withToolBindings(List.of(ToolBinding.of("bash"), ToolBinding.deferred("read_pdf")))
                    .withMaxRounds(5)
                    .withMetadata("memory", Map.of("strategy", "compact")),
            Map.of("cwd", "/tmp/project"), Instant.parse("2026-11-23T10:00:00Z"));

    private Sql sql;

    @BeforeEach
    void an_empty_table() {
        PGSimpleDataSource database = new PGSimpleDataSource();
        database.setUrl(System.getenv().getOrDefault("MC_JDBC_TEST_URL", "jdbc:postgresql://localhost:5433/postgres"));
        database.setUser(System.getenv().getOrDefault("MC_JDBC_TEST_USER", "postgres"));
        database.setPassword(System.getenv().getOrDefault("MC_JDBC_TEST_PASSWORD", "test"));
        try (Connection connection = database.getConnection()) {
            assumeTrue(connection.isValid(2));
        } catch (Exception e) {
            assumeTrue(false, "no Postgres reachable — skipping");
        }
        sql = Sql.of(database);
        sql.execute("DROP TABLE IF EXISTS mc_session");
    }

    private PgSessionRepository in(String namespace) {
        return new PgSessionRepository(sql, ScopeSupplier.withHome(new Namespace(namespace)), AccessFilterSupplier.ALL).initSchema();
    }

    @Test
    void a_session_comes_back_as_it_was_written_agent_and_metadata_included() {
        PgSessionRepository sessions = in("a");

        sessions.insert(SESSION);

        assertThat(sessions.findById(SESSION.id())).contains(SESSION);
        assertThatThrownBy(() -> sessions.insert(SESSION)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void a_session_is_changed_in_place() {
        PgSessionRepository sessions = in("a");
        sessions.insert(SESSION);

        sessions.update(SESSION.id(), session -> session.withMetadata("title", "Pictures"));

        assertThat(sessions.findById(SESSION.id()).orElseThrow().metadata())
                .containsEntry("title", "Pictures").containsEntry("cwd", "/tmp/project");
        assertThat(sessions.update(SessionId.of("unknown"), session -> session)).isEmpty();
    }

    @Test
    void sessions_are_listed_by_user_and_by_parent_and_deleted_one_at_a_time() {
        PgSessionRepository sessions = in("a");
        Session older = new Session(SessionId.of("older"), UserId.of("ada"), Optional.empty(), null, Map.of(),
                Instant.parse("2026-11-01T00:00:00Z"));
        Session child = new Session(SessionId.of("child"), UserId.of("ada"), Optional.ofNullable(SESSION.id()), null, Map.of(),
                Instant.parse("2026-11-24T00:00:00Z"));
        Session eves = new Session(SessionId.of("eves"), UserId.of("eve"), Optional.empty(), null, Map.of(),
                Instant.parse("2026-11-25T00:00:00Z"));
        for (Session session : List.of(older, SESSION, child, eves)) {
            sessions.insert(session);
        }

        assertThat(sessions.findByUser(UserId.of("ada"))).containsExactly(SESSION, older);
        assertThat(sessions.findByParent(SESSION.id())).containsExactly(child);
        assertThat(sessions.deleteById(child.id())).isTrue();
        assertThat(sessions.deleteById(child.id())).isFalse();
        assertThat(sessions.findByParent(SESSION.id())).isEmpty();
    }

    @Test
    void the_same_id_is_another_session_in_another_namespace() {
        in("a").insert(SESSION);

        assertThat(in("b").findById(SESSION.id())).isEmpty();
        in("b").insert(SESSION.withMetadata("title", "In b"));
        assertThat(in("a").findById(SESSION.id())).contains(SESSION);
    }

    @Test
    void a_list_holds_what_the_scope_may_read_and_the_query_returns_nothing_else() {
        AtomicReference<AccessFilter> readable = new AtomicReference<>(AccessFilter.ownedBy(UserId.of("ada")));
        PgSessionRepository sessions = new PgSessionRepository(sql, ScopeSupplier.withHome(new Namespace("a")),
                (action, type) -> readable.get()).initSchema();
        Session adas = owned("s1", "ada", null);
        Session bobs = owned("s2", "bob", null);
        Session bobsUnderAdas = owned("s3", "bob", "s1");
        Session systems = owned("s4", null, null);
        List.of(adas, bobs, bobsUnderAdas, systems).forEach(sessions::insert);

        assertThat(ids(sessions.findAll())).containsExactly("s1");
        assertThat(sessions.findByUser(UserId.of("bob"))).isEmpty();
        assertThat(sessions.findByParent(adas.id())).as("a child of another user").isEmpty();
        assertThat(sessions.findById(bobs.id())).as("one by its id is the caller's to check").isPresent();

        readable.set(AccessFilter.anyOf(List.of(AccessFilter.ownedBy(UserId.of("ada")), AccessFilter.keys(Set.of("s3")))));
        assertThat(ids(sessions.findAll())).containsExactly("s1", "s3");
        assertThat(ids(sessions.findByParent(adas.id()))).containsExactly("s3");

        readable.set(AccessFilter.none());
        assertThat(sessions.findAll()).isEmpty();

        readable.set(AccessFilter.all());
        assertThat(ids(sessions.findAll())).containsExactly("s1", "s2", "s3", "s4");
        assertThat(ids(sessions.findByUser(UserId.of("bob")))).containsExactly("s2");
    }

    private static Session owned(String id, String user, String parent) {
        return new Session(SessionId.of(id), user == null ? null : UserId.of(user),
                Optional.ofNullable(parent).map(SessionId::of), SESSION.agent(), Map.of(),
                Instant.parse("2026-11-23T10:00:00Z").plusSeconds(Integer.parseInt(id.substring(1))));
    }

    private static List<String> ids(List<Session> sessions) {
        return sessions.stream().map(session -> session.id().value()).toList();
    }
}
