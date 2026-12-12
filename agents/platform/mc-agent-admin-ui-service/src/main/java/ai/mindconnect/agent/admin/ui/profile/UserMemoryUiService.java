package ai.mindconnect.agent.admin.ui.profile;

import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.profile.UserMemoryComponent.OwnRow;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.tools.usermemory.MemoryEntry;
import ai.mindconnect.agent.tools.usermemory.UserMemoryService;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiToast;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Profile page, Memory tab: what agents remember about the signed-in user, shown and deleted by
 * the user.
 */
@UiEndpoint(name = "UserMemory", value = UserMemoryUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class UserMemoryUiService {

    public static final String API = "/admin/api/profile/memory";

    private final Supplier<Optional<UserMemoryService>> memoryIfAvailable;
    private final Supplier<Optional<AgentManagement>> agentManagement;

    public UserMemoryUiService(Supplier<Optional<UserMemoryService>> memoryIfAvailable,
                               Supplier<Optional<AgentManagement>> agentManagement) {
        this.memoryIfAvailable = memoryIfAvailable;
        this.agentManagement = agentManagement;
    }

    public Optional<UiNode> tab(UserId userId) {
        if (memoryIfAvailable.get().isEmpty()) return Optional.empty();
        return Optional.of(UiStack.of("profile-memory").gap(12)
                .child(UserMemoryComponent.profileHelp())
                .child(table(userId)));
    }

    @UiGet("/{row}")
    public UiPatch view(@UiValue UserId me, String row) {
        return memoryIfAvailable.get().flatMap(store -> OwnRow.parse(row)
                        .flatMap(r -> store.read(me, r.agentId(), r.name())))
                .map(entry -> DialogPatch.open(UserMemoryComponent.DIALOG_ID, entry.name(), UserMemoryComponent.detail(entry,
                agentNames())))
                .orElseGet(() -> UiPatch.of().toast(UiToast.error("That memory is gone.").title("Not found")));
    }

    @UiDelete("/{row}")
    public UiPatch delete(@UiValue UserId me, String row) {
        boolean deleted = memoryIfAvailable.get().flatMap(store -> OwnRow.parse(row)
                .map(r -> store.delete(me, r.agentId(), r.name()))).orElse(false);
        UiPatch patch = UiPatch.of()
                .patch(UiPatch.Operation.replace(UserMemoryComponent.PROFILE_TABLE_ID, table(me)));
        return deleted
                ? patch.toast(UiToast.success("The agents will no longer know it.").title("Memory deleted"))
                : patch.toast(UiToast.error("That memory is gone.").title("Not found"));
    }

    private UiNode table(UserId userId) {
        List<MemoryEntry> entries = memoryIfAvailable.get().map(store -> store.list(userId)).orElse(List.of());
        return UserMemoryComponent.table(UserMemoryComponent.PROFILE_TABLE_ID, API, entries, agentNames(), false);
    }

    private Function<AgentId, String> agentNames() {
        return UserMemoryComponent.agentNames(agentManagement.get().orElse(null));
    }
}
