package ai.mindconnect.agent.tools.usermemory;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserMemoryServiceTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");

    private final UserMemoryService service = new UserMemoryService(new MapUserMemoryRepository());

    @Test
    void writingUnderAnExistingNameReplacesTheEntryAndKeepsWhenItWasFirstWritten() {
        UserMemoryService.Written first = service.write(NewMemory.of(ALICE, "Preferred Language", MemoryType.FEEDBACK,
                "Answers in German").withContent("Always answer in German.").withSourceSessionId(SessionId.of("s1")));
        UserMemoryService.Written second = service.write(NewMemory.of(ALICE, "preferred_language", MemoryType.FEEDBACK,
                "Answers in English now").withContent("Switched to English.").withSourceSessionId(SessionId.of("s2")));

        assertThat(first.created()).isTrue();
        assertThat(second.created()).isFalse();
        assertThat(service.list(ALICE)).singleElement().satisfies(e -> {
            assertThat(e.name()).isEqualTo("preferred-language");
            assertThat(e.description()).isEqualTo("Answers in English now");
            assertThat(e.sourceSessionId()).isEqualTo(SessionId.of("s2"));
            assertThat(e.createdAt()).isEqualTo(first.entry().createdAt());
        });
    }

    @Test
    void everyUserHasAMemoryOfTheirOwn() {
        service.write(NewMemory.of(ALICE, "role", MemoryType.USER, "Buyer").withContent("Head of purchasing."));

        assertThat(service.list(BOB)).isEmpty();
        assertThat(service.read(BOB, "role")).isEmpty();
        assertThat(service.delete(BOB, "role")).isFalse();
        assertThat(service.read(ALICE, "role")).isPresent();
    }

    @Test
    void theListStartsWithTheMostRecentlyChangedEntry() throws InterruptedException {
        service.write(NewMemory.of(ALICE, "old", MemoryType.USER, "old").withContent("old"));
        Thread.sleep(5);
        service.write(NewMemory.of(ALICE, "new", MemoryType.USER, "new").withContent("new"));

        assertThat(service.list(ALICE)).extracting(MemoryEntry::name).containsExactly("new", "old");
    }

    @Test
    void theDescriptionIsFoldedIntoOneLine() {
        service.write(NewMemory.of(ALICE, "x", MemoryType.USER, "  two\n  lines ").withContent("c"));

        assertThat(service.read(ALICE, "x")).get().extracting(MemoryEntry::description).isEqualTo("two lines");
    }

    @Test
    void namesAreSafeAsFileNames() {
        assertThat(UserMemoryService.normaliseName("../../etc/passwd")).isEqualTo("etc-passwd");
        assertThat(UserMemoryService.normaliseName("Größe der Firma")).isEqualTo("groesse-der-firma");
        assertThatThrownBy(() -> UserMemoryService.normaliseName("  ..  ")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anEntryOutOfBoundsIsRefusedWithAReasonTheModelCanActOn() {
        assertThatThrownBy(() -> service.write(NewMemory.of(ALICE, "x", MemoryType.USER, "d".repeat(201))
                .withContent("c")))
                .hasMessageContaining("'description'");
        assertThatThrownBy(() -> service.write(NewMemory.of(ALICE, "x", MemoryType.USER, "d")
                .withContent("c".repeat(4001))))
                .hasMessageContaining("'content'");
    }

    @Test
    void withoutContentTheDescriptionIsTheMemory() {
        service.write(NewMemory.of(ALICE, "colour", MemoryType.USER, "Favourite colour is teal").withContent(" "));

        assertThat(service.read(ALICE, "colour")).get().extracting(MemoryEntry::content)
                .isEqualTo("Favourite colour is teal");
    }

    /**
     * A model may call memory_delete and memory_write on the same name in one
     * round, and the tools run in parallel. Whatever order they land in, what
     * the write reports must match what is stored: an entry that survives was
     * written after the delete, so the write created it.
     */
    @Test
    void aParallelWriteAndDeleteOfOneEntryLeaveAStateTheirResultsDescribe() throws Exception {
        UserMemoryService slow = new UserMemoryService(new MapUserMemoryRepository() {
            @Override public MemoryEntry save(MemoryEntry entry) {
                pause();
                return super.save(entry);
            }
            @Override public boolean delete(UserId userId, ai.mindconnect.agent.AgentId agentId, String name) {
                pause();
                return super.delete(userId, agentId, name);
            }
        });
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < 20; i++) {
                slow.write(NewMemory.of(ALICE, "prefs", MemoryType.USER, "old").withContent("old"));
                var write = pool.submit(() -> slow.write(NewMemory.of(ALICE, "prefs", MemoryType.USER, "new")
                        .withContent("new")));
                var delete = pool.submit(() -> slow.delete(ALICE, "prefs"));
                boolean created = write.get().created();
                delete.get();
                boolean exists = slow.read(ALICE, "prefs").isPresent();

                assertThat(exists && !created)
                        .as("round %d: the write said 'updated' but its entry outlived the delete", i)
                        .isFalse();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private static void pause() {
        try {
            Thread.sleep(5);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void anAgentsMemoryIsApartFromTheUsersOwnAndFromOtherAgents() {
        var secretary = ai.mindconnect.agent.AgentId.of("secretary");
        var coder = ai.mindconnect.agent.AgentId.of("coder");
        service.write(NewMemory.of(ALICE, "role", MemoryType.USER, "Head of purchasing").withContent("c"));
        service.write(NewMemory.of(ALICE, "role", MemoryType.PROJECT, "Books her travel via Egencia")
                .withAgentId(secretary).withContent("c"));
        service.write(NewMemory.of(ALICE, "stack", MemoryType.PROJECT, "Java 21")
                .withAgentId(coder).withContent("c"));

        assertThat(service.read(ALICE, "role")).get().extracting(MemoryEntry::description).isEqualTo("Head of purchasing");
        assertThat(service.read(ALICE, secretary, "role")).get().extracting(MemoryEntry::description)
                .isEqualTo("Books her travel via Egencia");
        assertThat(service.list(ALICE, secretary, MemoryReach.USER)).extracting(MemoryEntry::description)
                .containsExactly("Head of purchasing");
        assertThat(service.list(ALICE, secretary, MemoryReach.AGENT)).extracting(MemoryEntry::description)
                .containsExactly("Books her travel via Egencia");
        assertThat(service.list(ALICE, secretary, MemoryReach.BOTH)).extracting(MemoryEntry::name)
                .containsExactlyInAnyOrder("role", "role").hasSize(2);
        assertThat(service.list(ALICE)).hasSize(3);

        assertThat(service.delete(ALICE, secretary, "role")).isTrue();
        assertThat(service.read(ALICE, "role")).as("the user's own entry of the same name stays").isPresent();
    }

    @Test
    void anAdminSeesEveryUsersEntriesByUser() {
        service.write(NewMemory.of(BOB, "b", MemoryType.USER, "d").withContent("c"));
        service.write(NewMemory.of(ALICE, "a", MemoryType.USER, "d").withContent("c"));
        service.write(NewMemory.of(ALICE, "a", MemoryType.USER, "d")
                .withAgentId(ai.mindconnect.agent.AgentId.of("x")).withContent("c"));

        assertThat(service.listAll()).extracting(e -> e.userId().value()).containsExactly("alice", "alice", "bob");
    }

    @Test
    void aFullMemoryTakesUpdatesButNoNewEntries() {
        for (int i = 0; i < UserMemoryService.MAX_ENTRIES; i++) {
            service.write(NewMemory.of(ALICE, "m" + i, MemoryType.USER, "d").withContent("c"));
        }

        assertThat(service.write(NewMemory.of(ALICE, "m0", MemoryType.USER, "d2")
                .withContent("c2")).created()).isFalse();
        assertThatThrownBy(() -> service.write(NewMemory.of(ALICE, "one-more", MemoryType.USER, "d")
                .withContent("c")))
                .hasMessageContaining("delete an outdated one");
    }
}
