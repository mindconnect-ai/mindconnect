package ai.mindconnect.agent.admin.ui.memory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.profile.UserMemoryComponent;
import ai.mindconnect.agent.admin.ui.profile.UserMemoryComponent.Row;
import ai.mindconnect.agent.admin.ui.route.UserMemoryAdminRoutes;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tools.usermemory.MemoryEntry;
import ai.mindconnect.agent.tools.usermemory.MemoryReach;
import ai.mindconnect.agent.tools.usermemory.MemoryReadTool;
import ai.mindconnect.agent.tools.usermemory.MemoryWriteTool;
import ai.mindconnect.agent.tools.usermemory.UserMemoryService;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.ui.model.UiToast;

/**
 * Memories screen and an agent's Memory tab: the memory of every user in the current namespace,
 * for its admins.
 */
@UiEndpoint(name = "UserMemoryAdmin", value = UserMemoryAdminUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class UserMemoryAdminUiService {

    public static final String PAGE = "/admin/memories";
    public static final String API = "/admin/memories";

    static final String SEARCH_FORM_ID = "memory-search";

    static final String SHARED_MEMORY_FILTER = "shared";

    private final ManagementRuntime runtime;
    private final CurrentCaller currentCaller;

    public UserMemoryAdminUiService(ManagementRuntime runtime, CurrentCaller currentCaller) {
        this.runtime = runtime;
        this.currentCaller = currentCaller;
    }

    @UiGet
    public UiPage list(@UiQuery String user, @UiQuery String agent) {
        UiStack body = UiStack.of("admin-memory").gap(16)
                .child(UiText.of("admin-memory-help",
                        "What agents have remembered about the users of this namespace across chats. "
                        + "\"Shared by all agents\" is a user's own memory, which every agent with the "
                        + "memory tools sees; an agent's memory only that agent sees. Users see and delete "
                        + "their own entries on their profile; an agent's page shows what it keeps."))
                .child(searchForm(user, agent));
        if (!currentCaller.current().map(this::maySeeOtherUsersData).orElse(false)) {
            body.child(UiText.of("admin-memory-own",
                    "You see only your own entries: until this namespace names its admins, nobody sees "
                    + "what agents remember about other users."));
        }
        if (userMemoryService().isEmpty()) {
            body.child(UiText.of("admin-memory-off", "This runtime keeps no memory."));
        } else {
            body.child(adminTable(user, agent));
        }
        return UiPage.of(PAGE, body);
    }

    @UiPost("/search")
    public UiPage search(Map<String, Object> raw) {
        return list(string(raw, "q"), string(raw, "agent"));
    }

    @UiGet("/{row}")
    public UiPatch detail(String row) {
        Optional<UserMemoryService> store = userMemoryService();
        if (store.isEmpty()) return notFound();
        return Row.parse(row)
                .filter(r -> visible(r.userId()))
                .flatMap(r -> store.get().read(r.userId(), r.agentId(), r.name()))
                .map(entry -> DialogPatch.open(UserMemoryComponent.DIALOG_ID, entry.name(),
                        UserMemoryComponent.detail(entry, agentNames())))
                .orElseGet(UserMemoryAdminUiService::notFound);
    }

    @UiDelete("/{row}")
    public UiPatch delete(String row, @UiQuery String agent) {
        Optional<UserMemoryService> store = userMemoryService();
        if (store.isEmpty()) return notFound();
        boolean deleted = Row.parse(row).filter(r -> visible(r.userId()))
                .map(r -> store.get().delete(r.userId(), r.agentId(), r.name())).orElse(false);
        boolean onAgent = agent != null && !agent.isBlank();
        UiNode table = onAgent ? agentTable(AgentId.of(agent)) : adminTable(null, null);
        UiPatch patch = UiPatch.of().patch(UiPatch.Operation.replace(
                onAgent ? UserMemoryComponent.AGENT_TABLE_ID : UserMemoryComponent.ADMIN_TABLE_ID, table));
        return deleted
                ? patch.toast(UiToast.success("The user's agents will no longer know it.").title("Memory deleted"))
                : patch.toast(UiToast.error("That memory is gone.").title("Not found"));
    }

    public Optional<UiNode> agentTab(AgentId agentId, List<ToolBinding> tools) {
        if (userMemoryService().isEmpty()) return Optional.empty();
        List<MemoryEntry> entries = ownEntries(agentId);
        boolean keepsOwn = memoryReachOfWriteTool(tools).map(MemoryReach::includesAgent).orElse(false);
        if (!keepsOwn && entries.isEmpty()) return Optional.empty();
        String help = keepsOwn
                ? "What this agent keeps about each of its users in a memory of its own, across chats. No "
                  + "other agent sees it. The memory the users' agents share is on Data → Memory."
                : "This agent's memory tools no longer keep a memory of their own (scope), but these entries "
                  + "are left from before. The agent does not see them now.";
        return Optional.of(UiStack.of("agent-memory").gap(12)
                .child(UiText.of("agent-memory-help", help))
                .child(agentTable(agentId, entries)));
    }

    private UiNode adminTable(String user, String agent) {
        List<MemoryEntry> entries = userMemoryService().isEmpty() ? List.of() : visibleEntries();
        if (user != null && !user.isBlank()) {
            String needle = user.strip().toLowerCase(Locale.ROOT);
            entries = entries.stream()
                    .filter(e -> e.userId().value().toLowerCase(Locale.ROOT).contains(needle))
                    .toList();
        }
        if (agent != null && !agent.isBlank()) {
            entries = entries.stream()
                    .filter(e -> SHARED_MEMORY_FILTER.equals(agent)
                            ? e.shared() : !e.shared() && e.agentId().value().equals(agent))
                    .toList();
        }
        return UserMemoryComponent.table(UserMemoryComponent.ADMIN_TABLE_ID, API, entries,
                agentNames(), true);
    }

    private UiNode agentTable(AgentId agentId) {
        return agentTable(agentId, ownEntries(agentId));
    }

    private UiNode agentTable(AgentId agentId, List<MemoryEntry> entries) {
        return UserMemoryComponent.table(UserMemoryComponent.AGENT_TABLE_ID, API, entries,
                agentNames(), true, "?agent=" + agentId.value());
    }

    private List<MemoryEntry> ownEntries(AgentId agentId) {
        return visibleEntries().stream().filter(e -> agentId.equals(e.agentId())).toList();
    }

    private List<MemoryEntry> visibleEntries() {
        Optional<UserId> asking = currentCaller.current();
        List<MemoryEntry> all = userMemoryService().orElseThrow().listAll();
        if (asking.isPresent() && maySeeOtherUsersData(asking.get())) return all;
        return all.stream().filter(e -> asking.map(e.userId()::equals).orElse(false)).toList();
    }

    private boolean visible(UserId owner) {
        return currentCaller.current().map(asking -> maySeeOtherUsersData(asking)
                || runtime.accessGuard().allows(asking, AccessAction.READ, new AccessResource.Session(null, owner)))
                .orElse(false);
    }

    private boolean maySeeOtherUsersData(UserId asking) {
        return runtime.accessGuard().allows(asking, AccessAction.READ, AccessResource.Session.any());
    }

    private static Optional<MemoryReach> memoryReachOfWriteTool(List<ToolBinding> tools) {
        Optional<ToolBinding> write = binding(tools, MemoryWriteTool.NAME);
        return write.or(() -> binding(tools, MemoryReadTool.NAME)).map(MemoryReach::of);
    }

    private static Optional<ToolBinding> binding(List<ToolBinding> tools, String name) {
        return tools.stream().filter(t -> name.equals(t.name())).findFirst();
    }

    private UiForm searchForm(String user, String agent) {
        UiForm form = UiForm.of(SEARCH_FORM_ID, null);
        form.field(UiField.text("q", "", user == null ? "" : user)
                .asEditable()
                .icon("search")
                .placeholder("Filter by user…")
                .onChange(UserMemoryAdminRoutes.search(SEARCH_FORM_ID)));
        Map<String, String> options = new LinkedHashMap<>();
        options.put("", "All memories");
        options.put(SHARED_MEMORY_FILTER, "Shared by all agents");
        Function<AgentId, String> names = agentNames();
        if (userMemoryService().isPresent()) {
            visibleEntries().stream().filter(e -> !e.shared()).map(MemoryEntry::agentId).distinct()
                    .forEach(owner -> {
                        String name = names.apply(owner);
                        options.put(owner.value(), "Agent: " + (name == null ? owner.value() : name));
                    });
        }
        form.field(UiField.select("agent", "", agent == null ? "" : agent, options.entrySet().stream()
                        .map(o -> UiField.Option.of(o.getKey(), o.getValue())).toList())
                .asEditable()
                .onChange(UserMemoryAdminRoutes.search(SEARCH_FORM_ID)));
        return form;
    }

    private Function<AgentId, String> agentNames() {
        return UserMemoryComponent.agentNames(agentManagement());
    }

    private static String string(Map<String, Object> raw, String key) {
        Object value = raw == null ? null : raw.get(key);
        return value == null ? null : value.toString();
    }

    private static UiPatch notFound() {
        return UiPatch.of().toast(UiToast.error("That memory is gone.").title("Not found"));
    }

    private Optional<UserMemoryService> userMemoryService() {
        return runtime.find(UserMemoryService.class);
    }

    private AgentManagement agentManagement() {
        return runtime.agentManagement();
    }
}
