package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.tools.usermemory.MemoryEntry;
import ai.mindconnect.agent.tools.usermemory.MemoryType;
import ai.mindconnect.agent.tools.usermemory.NewMemory;
import ai.mindconnect.agent.tools.usermemory.OwnMemoryService;
import ai.mindconnect.agent.tools.usermemory.UserMemoryService;

/**
 * The runtime hands out a user's memory as their own: Anna reads and deletes her entries; Ben, another user, finds
 * none of them and deletes none; the system and nobody have no memory of their own and are refused. The system
 * reaches every user's memory through the {@link UserMemoryService}.
 */
class OwnMemoryAccessTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId BEN = UserId.of("ben");
    private static final AgentId SECRETARY = AgentId.of("secretary");

    @TempDir
    Path data;

    private LocalManagementRuntime runtime;

    @BeforeEach
    void setUp() {
        runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .dataDirectory(data).without(SessionTitleGeneratorPlugin.class).build();
        UserMemoryService memory = runtime.get(UserMemoryService.class);
        runtime.scopeSupplier().runIn(Scope.system(ACME), () -> {
            memory.write(NewMemory.of(ANNA, "role", MemoryType.USER, "Buyer").withContent("c"));
            memory.write(NewMemory.of(ANNA, "travel", MemoryType.PROJECT, "Egencia").withAgentId(SECRETARY)
                    .withContent("c"));
        });
    }

    @AfterEach
    void tearDown() {
        runtime.close();
    }

    @Test
    void the_user_reaches_her_own_memory() {
        OwnMemoryService annas = own(Scope.of(ACME, ANNA));

        assertThat(annas.getEntries()).extracting(MemoryEntry::description)
                .containsExactlyInAnyOrder("Buyer", "Egencia");
        assertThat(annas.findEntry(SECRETARY, "travel")).isPresent();
        assertThat(annas.delete(null, "role")).isTrue();
        assertThat(annas.getEntries()).extracting(MemoryEntry::description).containsExactly("Egencia");
    }

    @Test
    void another_user_finds_nothing_of_it_and_deletes_nothing() {
        OwnMemoryService bens = own(Scope.of(ACME, BEN));

        assertThat(bens.getEntries()).isEmpty();
        assertThat(bens.findEntry(null, "role")).isEmpty();
        assertThat(bens.findEntry(SECRETARY, "travel")).isEmpty();
        assertThat(bens.delete(null, "role")).isFalse();
        assertThat(own(Scope.of(ACME, ANNA)).findEntry(null, "role")).isPresent();
    }

    @Test
    void the_system_and_nobody_have_no_memory_of_their_own_and_the_system_reads_every_users() {
        for (Scope userless : new Scope[] {Scope.system(ACME), Scope.of(ACME)}) {
            OwnMemoryService none = own(userless);
            assertThatThrownBy(none::getEntries).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> none.findEntry(null, "role")).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> none.delete(null, "role")).isInstanceOf(IllegalStateException.class);
        }
        assertThat(runtime.scopeSupplier().runIn(Scope.system(ACME),
                () -> runtime.get(UserMemoryService.class).read(ANNA, "role"))).isPresent();
    }

    private OwnMemoryService own(Scope scope) {
        return runtime.in(scope).get(OwnMemoryService.class);
    }
}
