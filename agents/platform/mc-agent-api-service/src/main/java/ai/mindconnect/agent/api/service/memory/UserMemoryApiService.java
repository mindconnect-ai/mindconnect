package ai.mindconnect.agent.api.service.memory;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tools.usermemory.MemoryEntry;
import ai.mindconnect.agent.tools.usermemory.UserMemoryService;

/**
 * What agents remember about the users of the caller's namespace, for who oversees it: whoever may read every
 * user's sessions sees and deletes every user's entries, anybody else only their own. The memory service itself
 * asks nobody who calls.
 */
public final class UserMemoryApiService {

    /** As an agent filter: the memory all of a user's agents share, not one agent's own. */
    public static final String SHARED = "shared";

    private final ManagementRuntime runtime;

    public UserMemoryApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    /** Whether the caller sees what agents remember about other users. */
    public boolean seesOtherUsers() {
        return runtime.scope().userIfAny().map(this::maySeeOtherUsersData).orElse(false);
    }

    /**
     * The entries the caller may see: of the users whose id contains {@code user}, and of the agent {@code agent}
     * names, {@link #SHARED} for the shared memory; all of them without a filter.
     */
    public List<MemoryEntry> getEntries(String user, String agent) {
        String needle = user == null || user.isBlank() ? null : user.strip().toLowerCase(Locale.ROOT);
        String owner = agent == null || agent.isBlank() ? null : agent.strip();
        return visibleEntries().stream()
                .filter(entry -> needle == null || entry.userId().value().toLowerCase(Locale.ROOT).contains(needle))
                .filter(entry -> owner == null || (SHARED.equals(owner) ? entry.shared()
                        : !entry.shared() && entry.agentId().value().equals(owner)))
                .toList();
    }

    /** The entry of {@code owner}, in the shared memory when {@code agentId} is null; empty for one the caller may not see. */
    public Optional<MemoryEntry> findEntry(UserId owner, AgentId agentId, String name) {
        return visible(owner) ? userMemoryService().read(owner, agentId, name) : Optional.empty();
    }

    /** Whether there was such an entry the caller may see; it is gone then. */
    public boolean delete(UserId owner, AgentId agentId, String name) {
        return visible(owner) && userMemoryService().delete(owner, agentId, name);
    }

    private List<MemoryEntry> visibleEntries() {
        Optional<UserId> asking = runtime.scope().userIfAny();
        List<MemoryEntry> all = userMemoryService().listAll();
        if (asking.isPresent() && maySeeOtherUsersData(asking.get())) {
            return all;
        }
        return all.stream().filter(entry -> asking.map(entry.userId()::equals).orElse(false)).toList();
    }

    private boolean visible(UserId owner) {
        return runtime.scope().userIfAny().map(asking -> maySeeOtherUsersData(asking)
                || runtime.accessGuard().allows(asking, AccessAction.READ, new AccessResource.Session(null, owner)))
                .orElse(false);
    }

    private boolean maySeeOtherUsersData(UserId asking) {
        return runtime.accessGuard().allows(asking, AccessAction.READ, AccessResource.Session.any());
    }

    private UserMemoryService userMemoryService() {
        return runtime.find(UserMemoryService.class).orElseThrow(() -> new NotConfiguredException("Memory"));
    }
}
