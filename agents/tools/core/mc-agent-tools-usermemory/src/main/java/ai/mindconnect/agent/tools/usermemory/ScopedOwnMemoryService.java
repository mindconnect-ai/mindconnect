package ai.mindconnect.agent.tools.usermemory;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.ScopeSupplier;

/** The {@link OwnMemoryService} of the user the scope names at each call, on the runtime's {@link UserMemoryService}. */
public final class ScopedOwnMemoryService implements OwnMemoryService {

    private final UserMemoryService memory;
    private final ScopeSupplier scope;

    public ScopedOwnMemoryService(UserMemoryService memory, ScopeSupplier scope) {
        this.memory = memory;
        this.scope = scope;
    }

    @Override
    public List<MemoryEntry> getEntries() {
        return memory.list(user());
    }

    @Override
    public Optional<MemoryEntry> findEntry(AgentId agentId, String name) {
        return memory.read(user(), agentId, name);
    }

    @Override
    public boolean delete(AgentId agentId, String name) {
        return memory.delete(user(), agentId, name);
    }

    private UserId user() {
        return scope.get().userIfAny().orElseThrow(() -> new IllegalStateException("The scope has no user"));
    }
}
