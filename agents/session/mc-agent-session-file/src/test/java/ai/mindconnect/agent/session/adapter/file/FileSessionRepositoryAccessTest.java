package ai.mindconnect.agent.session.adapter.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.jackson.JsonMapperFactory;

/** A list on files holds the sessions the scope may read: the others are left out as they are read. */
class FileSessionRepositoryAccessTest {

    @TempDir
    Path directory;

    @Test
    void a_list_holds_what_the_scope_may_read() {
        ObjectMapper json = new JsonMapperFactory(List.of(new IdJsonModule())).create()
                .registerModule(new JavaTimeModule());
        AtomicReference<AccessFilter> readable = new AtomicReference<>(AccessFilter.ownedBy(UserId.of("ada")));
        FileSessionRepository sessions = new FileSessionRepository(directory, json,
                ScopeSupplier.withHome(new Namespace("test")), (action, type) -> readable.get());
        List.of(owned("s1", "ada", null), owned("s2", "bob", null), owned("s3", "bob", "s1"), owned("s4", null, null))
                .forEach(sessions::insert);

        assertThat(ids(sessions.findAll())).containsExactly("s1");
        assertThat(sessions.findByUser(UserId.of("bob"))).isEmpty();
        assertThat(sessions.findByParent(SessionId.of("s1"))).isEmpty();
        assertThat(sessions.findById(SessionId.of("s2"))).as("one by its id is the caller's to check").isPresent();

        readable.set(AccessFilter.keys(Set.of("s3")));
        assertThat(ids(sessions.findByParent(SessionId.of("s1")))).containsExactly("s3");

        readable.set(AccessFilter.all());
        assertThat(ids(sessions.findAll())).containsExactly("s1", "s2", "s3", "s4");
    }

    private static Session owned(String id, String user, String parent) {
        return new Session(SessionId.of(id), user == null ? null : UserId.of(user),
                Optional.ofNullable(parent).map(SessionId::of), null, Map.of(),
                Instant.parse("2026-11-29T10:00:00Z").plusSeconds(Integer.parseInt(id.substring(1))));
    }

    private static List<String> ids(List<Session> sessions) {
        return sessions.stream().map(session -> session.id().value()).toList();
    }
}
