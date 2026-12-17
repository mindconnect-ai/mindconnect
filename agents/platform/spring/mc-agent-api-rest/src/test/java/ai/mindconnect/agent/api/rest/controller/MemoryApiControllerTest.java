package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.service.RegistryRuntime;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tools.usermemory.adapter.memory.InMemoryUserMemoryRepository;
import ai.mindconnect.agent.tools.usermemory.MemoryEntry;
import ai.mindconnect.agent.tools.usermemory.MemoryType;
import ai.mindconnect.agent.tools.usermemory.NewMemory;
import ai.mindconnect.agent.tools.usermemory.OwnMemoryService;
import ai.mindconnect.agent.tools.usermemory.ScopedOwnMemoryService;
import ai.mindconnect.agent.tools.usermemory.UserMemoryService;
import org.junit.jupiter.api.Test;


import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The REST API reads and deletes the memory of the user the request acts for, never anyone else's. */
class MemoryApiControllerTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");
    private static final AgentId SECRETARY = AgentId.of("secretary");

    private final UserMemoryService memory = new UserMemoryService(new InMemoryUserMemoryRepository(ScopeSupplier.local()));
    private final ThreadBoundScopeSupplier scope = ScopeSupplier.withHome(Scope.of(Namespace.DEFAULT, ALICE));
    private final MemoryApiController controller = new MemoryApiController(runtimeWith(memory));

    private LocalManagementRuntime runtimeWith(UserMemoryService kept) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(ScopeSupplier.class, () -> scope);
        if (kept != null) {
            registry.provide(OwnMemoryService.class, () -> new ScopedOwnMemoryService(kept, scope));
        }
        return RegistryRuntime.over(registry);
    }

    @Test
    void theCallerListsTheirOwnEntriesAndNarrowsToOneMemory() {
        memory.write(NewMemory.of(ALICE, "role", MemoryType.USER, "Buyer").withContent("c"));
        memory.write(NewMemory.of(ALICE, "travel", MemoryType.PROJECT, "Egencia")
                .withAgentId(SECRETARY).withContent("c"));
        memory.write(NewMemory.of(BOB, "role", MemoryType.USER, "Engineer").withContent("c"));

        assertThat(controller.list(null).data()).extracting(MemoryEntry::description)
                .containsExactlyInAnyOrder("Buyer", "Egencia");
        assertThat(controller.list("shared").data()).extracting(MemoryEntry::description).containsExactly("Buyer");
        assertThatThrownBy(() -> controller.list("SHARED")).as("no agent id is upper case: refused, 400")
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(controller.list("secretary").data()).extracting(MemoryEntry::description).containsExactly("Egencia");
    }

    @Test
    void getAndDeleteReachOnlyTheCallersOwnEntry() {
        memory.write(NewMemory.of(BOB, "role", MemoryType.USER, "Engineer").withContent("c"));
        memory.write(NewMemory.of(ALICE, "travel", MemoryType.PROJECT, "Egencia")
                .withAgentId(SECRETARY).withContent("c"));

        assertThatThrownBy(() -> controller.get("role", null)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> controller.delete("role", null)).isInstanceOf(NotFoundException.class);
        assertThat(memory.read(BOB, "role")).isPresent();

        assertThatThrownBy(() -> controller.get("travel", null))
                .as("an agent's entry is found only with its agent").isInstanceOf(NotFoundException.class);
        assertThat(controller.get("travel", "secretary").getBody().description()).isEqualTo("Egencia");
        assertThat(controller.delete("travel", "secretary").getStatusCode().value()).isEqualTo(204);
        assertThat(memory.list(ALICE)).isEmpty();
    }

    @Test
    void aNameOfNothingIsABadRequestAndNoMemoryIsNotConfigured() {
        assertThatThrownBy(() -> controller.get("...", null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new ApiErrorAdvice().invalid(new IllegalArgumentException("x")).getStatusCode().value()).isEqualTo(400);
        assertThatThrownBy(() -> new MemoryApiController(runtimeWith(null)).list(null))
                .isInstanceOf(NotConfiguredException.class);
    }
}
