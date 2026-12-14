package ai.mindconnect.agent.tools.usermemory.adapter.pg;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tools.usermemory.MemoryEntry;
import ai.mindconnect.agent.tools.usermemory.MemoryType;
import ai.mindconnect.jdbc.Sql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;

class PgUserMemoryRepositoryTest {

    private static final UserId ALICE = UserId.of("alice@example.com");
    private static final UserId BOB = UserId.of("bob");

    private Sql sql;
    private PgUserMemoryRepository repo;

    @BeforeEach
    void setUp() {
        sql = TestDb.fresh("mc_user_memory");
        repo = new PgUserMemoryRepository(sql, ScopeSupplier.withHome(new Namespace("acme"))).initSchema();
    }

    @Test
    void anEntryIsKeyedByUserAndNameAndReplacedOnSave() {
        MemoryEntry first = entry(ALICE, "role", "Buyer");
        repo.save(first);
        MemoryEntry second = entry(ALICE, "role", "Head of purchasing");
        repo.save(second);

        assertThat(repo.find(ALICE, null, "role")).contains(second);
        assertThat(repo.findByUserId(ALICE)).containsExactly(second);
    }

    @Test
    void theSameNameBelongsToEachUserSeparately() {
        repo.save(entry(ALICE, "role", "Buyer"));
        repo.save(entry(BOB, "role", "Engineer"));

        assertThat(repo.findByUserId(BOB)).extracting(MemoryEntry::description).containsExactly("Engineer");
        assertThat(repo.delete(BOB, null, "role")).isTrue();
        assertThat(repo.find(ALICE, null, "role")).isPresent();
        assertThat(repo.delete(BOB, null, "role")).isFalse();
    }

    @Test
    void anotherNamespaceSeesNothing() {
        repo.save(entry(ALICE, "role", "Buyer"));

        PgUserMemoryRepository other = new PgUserMemoryRepository(sql, ScopeSupplier.withHome(new Namespace("other"))).initSchema();
        assertThat(other.findByUserId(ALICE)).isEmpty();
        assertThat(other.find(ALICE, null, "role")).isEmpty();
    }

    @Test
    void anAgentsEntryHasAKeyOfItsOwnBesideTheUsersOfTheSameName() {
        AgentId secretary = AgentId.of("secretary");
        repo.save(entry(ALICE, "role", "Buyer"));
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        repo.save(new MemoryEntry(ALICE, secretary, "role", MemoryType.PROJECT, "Travel desk", "c", null, now, now));

        assertThat(repo.find(ALICE, secretary, "role")).get().extracting(MemoryEntry::description).isEqualTo("Travel desk");
        assertThat(repo.find(ALICE, null, "role")).get().extracting(MemoryEntry::description).isEqualTo("Buyer");
        assertThat(repo.findByUserId(ALICE)).hasSize(2);
        assertThat(repo.findAll()).hasSize(2);
        assertThat(repo.delete(ALICE, secretary, "role")).isTrue();
        assertThat(repo.findByUserId(ALICE)).singleElement().extracting(MemoryEntry::agentId).isNull();
    }

    private static MemoryEntry entry(UserId user, String name, String description) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        return new MemoryEntry(user, name, MemoryType.USER, description, "content",
                SessionId.of("s1"), now, now);
    }
}
