package ai.mindconnect.agent.admin.ui.session;

import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.admin.ui.route.MemoryAdminRoutes;
import ai.mindconnect.agent.admin.ui.profile.UserMemoryComponent;
import ai.mindconnect.agent.admin.ui.profile.UserMemoryComponent.Row;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.tools.usermemory.MemoryEntry;
import ai.mindconnect.agent.tools.usermemory.MemoryReach;
import ai.mindconnect.agent.tools.usermemory.MemoryReadTool;
import ai.mindconnect.agent.tools.usermemory.MemoryWriteTool;
import ai.mindconnect.agent.tools.usermemory.UserMemoryService;
import ai.mindconnect.agent.api.service.auth.Oversight;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.ui.model.UiToast;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The admin's view of the memory of every user in the current namespace, and
 * the "Memory" tab of an agent's page. For admins of the namespace only; one
 * who does not oversee others there ({@link Oversight}) sees only their own.
 */
@UiEndpoint(name = "MemoryAdmin", value = MemoryAdminUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class MemoryAdminUiService {

    /** The screen's address in the browser. */
    public static final String PAGE = "/admin/memories";
    public static final String API = "/admin/api/memories";

    static final String SEARCH_FORM_ID = "memory-search";

    /** The memory filter's value for the memory every agent of a user shares. */
    static final String SHARED = "shared";

    /** Empty on a runtime without the memory. */
    private final Supplier<Optional<UserMemoryService>> memory;
    /** For the agents' names; empty leaves their ids. */
    private final Supplier<Optional<AgentManagement>> agentManagement;
    private final Oversight oversight;
    /** Who is asking; empty when nobody is signed in. */
    private final Supplier<Optional<UserId>> caller;

    public MemoryAdminUiService(Supplier<Optional<UserMemoryService>> memory,
                                Supplier<Optional<AgentManagement>> agentManagement,
                                Oversight oversight, Supplier<Optional<UserId>> caller) {
        this.memory = memory;
        this.agentManagement = agentManagement;
        this.oversight = oversight;
        this.caller = caller;
    }

    /** The page, filtered by the text in the user ids and by {@code agent}: all, {@value #SHARED} or an agent's id. */
    @UiGet
    public UiPage list(@UiQuery String user, @UiQuery String agent) {
        UiStack body = UiStack.of("admin-memory").gap(16)
                .child(UiText.of("admin-memory-help",
                        "What agents have remembered about the users of this namespace across chats. "
                        + "\"Shared by all agents\" is a user's own memory, which every agent with the "
                        + "memory tools sees; an agent's memory only that agent sees. Users see and delete "
                        + "their own entries on their profile; an agent's page shows what it keeps."))
                .child(searchForm(user, agent));
        if (!caller.get().map(oversight::overseesOthers).orElse(false)) {
            body.child(UiText.of("admin-memory-own",
                    "You see only your own entries: until this namespace names its admins, nobody sees "
                    + "what agents remember about other users."));
        }
        if (memory.get().isEmpty()) {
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

    /** The entry of the table row as a dialog; a toast for one that is gone or not the caller's to see. */
    @UiGet("/{row}")
    public UiPatch view(String row) {
        Optional<UserMemoryService> store = memory.get();
        if (store.isEmpty()) return notFound();
        return Row.parse(row)
                .filter(r -> visible(r.userId()))
                .flatMap(r -> store.get().read(r.userId(), r.agentId(), r.name()))
                .map(entry -> DialogPatch.open(UserMemoryComponent.DIALOG_ID, entry.name(),
                        UserMemoryComponent.detail(entry, agentNames())))
                .orElseGet(MemoryAdminUiService::notFound);
    }

    /** Redraws the table the entry was deleted from: an agent's tab when {@code agent} names one. */
    @UiDelete("/{row}")
    public UiPatch delete(String row, @UiQuery String agent) {
        Optional<UserMemoryService> store = memory.get();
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

    /**
     * Shown when the agent's memory tools reach an own memory — or when entries
     * of it are left, so they can still be seen and deleted. The shared memory
     * is not here: it belongs to no agent.
     */
    public Optional<UiNode> agentTab(AgentId agentId, List<ToolBinding> tools) {
        if (memory.get().isEmpty()) return Optional.empty();
        List<MemoryEntry> entries = ownEntries(agentId);
        boolean keepsOwn = reach(tools).map(MemoryReach::includesAgent).orElse(false);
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
        List<MemoryEntry> entries = memory.get().isEmpty() ? List.of() : visibleEntries();
        if (user != null && !user.isBlank()) {
            String needle = user.strip().toLowerCase(Locale.ROOT);
            entries = entries.stream()
                    .filter(e -> e.userId().value().toLowerCase(Locale.ROOT).contains(needle))
                    .toList();
        }
        if (agent != null && !agent.isBlank()) {
            entries = entries.stream()
                    .filter(e -> SHARED.equals(agent) ? e.shared() : !e.shared() && e.agentId().value().equals(agent))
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

    /** Every entry the caller may see: all of them, or their own while they oversee nobody else. */
    private List<MemoryEntry> visibleEntries() {
        Optional<UserId> asking = caller.get();
        List<MemoryEntry> all = memory.get().orElseThrow().listAll();
        if (asking.isPresent() && oversight.overseesOthers(asking.get())) return all;
        return all.stream().filter(e -> asking.map(e.userId()::equals).orElse(false)).toList();
    }

    private boolean visible(UserId owner) {
        return caller.get().map(asking -> oversight.sees(asking, owner)).orElse(false);
    }

    /** The reach of the agent's memory tools — the write tool's binding decides, as in the prompt. */
    private static Optional<MemoryReach> reach(List<ToolBinding> tools) {
        Optional<ToolBinding> write = binding(tools, MemoryWriteTool.NAME);
        return write.or(() -> binding(tools, MemoryReadTool.NAME)).map(MemoryReach::of);
    }

    private static Optional<ToolBinding> binding(List<ToolBinding> tools, String name) {
        return tools.stream().filter(t -> name.equals(t.name())).findFirst();
    }

    /** The memory filter: all, the shared memory, or one agent's — every agent that keeps entries. */
    private UiForm searchForm(String user, String agent) {
        UiForm form = UiForm.of(SEARCH_FORM_ID, null);
        form.field(UiField.text("q", "", user == null ? "" : user)
                .asEditable()
                .icon("search")
                .placeholder("Filter by user…")
                .onChange(MemoryAdminRoutes.search(SEARCH_FORM_ID)));
        Map<String, String> options = new LinkedHashMap<>();
        options.put("", "All memories");
        options.put(SHARED, "Shared by all agents");
        Function<AgentId, String> names = agentNames();
        if (memory.get().isPresent()) {
            visibleEntries().stream().filter(e -> !e.shared()).map(MemoryEntry::agentId).distinct()
                    .forEach(owner -> {
                        String name = names.apply(owner);
                        options.put(owner.value(), "Agent: " + (name == null ? owner.value() : name));
                    });
        }
        form.field(UiField.select("agent", "", agent == null ? "" : agent, options.entrySet().stream()
                        .map(o -> UiField.Option.of(o.getKey(), o.getValue())).toList())
                .asEditable()
                .onChange(MemoryAdminRoutes.search(SEARCH_FORM_ID)));
        return form;
    }

    private Function<AgentId, String> agentNames() {
        return UserMemoryComponent.agentNames(agentManagement.get().orElse(null));
    }

    private static String string(Map<String, Object> raw, String key) {
        Object value = raw == null ? null : raw.get(key);
        return value == null ? null : value.toString();
    }

    private static UiPatch notFound() {
        return UiPatch.of().toast(UiToast.error("That memory is gone.").title("Not found"));
    }
}
