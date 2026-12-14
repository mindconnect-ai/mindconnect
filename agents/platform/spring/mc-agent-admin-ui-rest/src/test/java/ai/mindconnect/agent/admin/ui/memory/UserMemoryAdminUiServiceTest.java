package ai.mindconnect.agent.admin.ui.memory;

import ai.mindconnect.agent.admin.ui.profile.UserMemoryComponent;
import ai.mindconnect.agent.admin.ui.profile.UserMemoryComponent.Row;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.RegistryRuntime;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tools.usermemory.adapter.memory.InMemoryUserMemoryRepository;
import ai.mindconnect.agent.tools.usermemory.MemoryEntry;
import ai.mindconnect.agent.tools.usermemory.MemoryType;
import ai.mindconnect.agent.tools.usermemory.NewMemory;
import ai.mindconnect.agent.tools.usermemory.UserMemoryService;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The admin sees every user's entries in the namespace, filters them by user, and deletes any —
 * the one user of an installation without sign-in too. In the open default namespace with
 * sign-in on, each user sees and deletes only their own.
 */
class UserMemoryAdminUiServiceTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");
    private static final UserId CAROL = UserId.of("carol");

    private final UserMemoryService memory = new UserMemoryService(new InMemoryUserMemoryRepository(ScopeSupplier.local()));
    private final AtomicReference<UserId> caller = new AtomicReference<>(ALICE);
    private final UserMemoryAdminUiService service = service(openDefault(), false);

    @Test
    void thePageListsEveryUsersEntriesWithTheUser() throws Exception {
        memory.write(NewMemory.of(UserId.of("alice"), "role", MemoryType.USER, "Head of purchasing")
                .withContent("c"));
        memory.write(NewMemory.of(UserId.of("bob"), "stack", MemoryType.PROJECT, "Java 21").withContent("c"));

        String page = json(service.list(null, null));

        assertThat(page).contains("/admin/memories", UserMemoryComponent.ADMIN_TABLE_ID, "Memory (2)",
                "Head of purchasing", "Java 21", "\"alice\"", "\"bob\"");
    }

    @Test
    void theFilterKeepsTheUsersWhoseIdContainsTheText() throws Exception {
        memory.write(NewMemory.of(UserId.of("alice"), "role", MemoryType.USER, "Head of purchasing")
                .withContent("c"));
        memory.write(NewMemory.of(UserId.of("bob"), "stack", MemoryType.PROJECT, "Java 21").withContent("c"));

        assertThat(json(service.search(Map.of("q", "ALI")))).contains("Head of purchasing")
                .doesNotContain("Java 21");
    }

    @Test
    void anAdminDeletesAnyUsersEntry() throws Exception {
        MemoryEntry bobs = memory.write(NewMemory.of(UserId.of("bob"), "stack", MemoryType.PROJECT, "Java 21")
                .withContent("c")).entry();

        assertThat(json(service.detail(Row.of(bobs).id()))).contains("Java 21");
        assertThat(json(service.delete(Row.of(bobs).id(), null))).contains("Memory deleted");
        assertThat(memory.list(UserId.of("bob"))).isEmpty();
    }

    @Test
    void theMemoryFilterNarrowsToTheSharedMemoryOrOneAgents() throws Exception {
        memory.write(NewMemory.of(UserId.of("alice"), "role", MemoryType.USER, "Head of purchasing")
                .withContent("c"));
        memory.write(NewMemory.of(UserId.of("alice"), "travel", MemoryType.PROJECT, "Egencia")
                .withAgentId(AgentId.of("sec")).withContent("c"));

        assertThat(json(service.search(Map.of("agent", "shared")))).contains("Head of purchasing")
                .doesNotContain("Egencia");
        assertThat(json(service.search(Map.of("agent", "sec")))).contains("Egencia")
                .doesNotContain("Head of purchasing");
        assertThat(json(service.list(null, null))).as("the filter offers the agent that keeps entries")
                .contains("Agent: sec", "All memories");
    }

    @Test
    void anAgentWithItsOwnMemoryGetsATabWithWhatItKeepsAboutItsUsers() throws Exception {
        Agent secretary = agent("secretary", "agent");
        memory.write(NewMemory.of(UserId.of("alice"), "travel", MemoryType.PROJECT, "Egencia")
                .withAgentId(secretary.id()).withContent("c"));
        memory.write(NewMemory.of(UserId.of("bob"), "hotel", MemoryType.PROJECT, "Marriott")
                .withAgentId(secretary.id()).withContent("c"));
        memory.write(NewMemory.of(UserId.of("alice"), "role", MemoryType.USER, "Head of purchasing")
                .withContent("c"));

        String tab = json(service.agentTab(secretary.id(), secretary.tools()).orElseThrow());

        assertThat(tab).contains(UserMemoryComponent.AGENT_TABLE_ID, "Egencia", "Marriott", "\"alice\"", "\"bob\"",
                "?agent=" + secretary.id().value()).doesNotContain("Head of purchasing");
    }

    @Test
    void anAgentOnTheSharedMemoryHasNoTabUnlessEntriesOfItsOwnAreLeft() throws Exception {
        Agent chat = agent("default-chat", null);
        assertThat(service.agentTab(chat.id(), chat.tools())).isEmpty();
        assertThat(service.agentTab(agent("plain", "user").id(), agent("plain", "user").tools())).isEmpty();

        memory.write(NewMemory.of(UserId.of("alice"), "old", MemoryType.USER, "Left from before")
                .withAgentId(chat.id()).withContent("c"));
        assertThat(json(service.agentTab(chat.id(), chat.tools()).orElseThrow())).contains("left from before",
                "Left from before");
    }

    @Test
    void aDeleteFromTheAgentsTabRedrawsThatTable() throws Exception {
        Agent secretary = agent("secretary", "agent");
        MemoryEntry travel = memory.write(NewMemory.of(UserId.of("alice"), "travel", MemoryType.PROJECT, "Egencia")
                .withAgentId(secretary.id()).withContent("c")).entry();

        String patch = json(service.delete(Row.of(travel).id(), secretary.id().value()));

        assertThat(patch).contains(UserMemoryComponent.AGENT_TABLE_ID, "Memory deleted")
                .doesNotContain(UserMemoryComponent.ADMIN_TABLE_ID);
    }

    /** What the tab is asked with: an agent's id and its tools. */
    private record Agent(AgentId id, List<ToolBinding> tools) { }

    private static Agent agent(String name, String scope) {
        List<ToolBinding> tools = scope == null
                ? List.of(ToolBinding.of("memory_write"))
                : List.of(ToolBinding.of("memory_write").withOverrides(Map.of("scope", scope)));
        return new Agent(AgentId.random(), tools);
    }

    @Test
    void withoutTheMemoryThePageSaysSo() throws Exception {
        assertThat(json(new UserMemoryAdminUiService(runtime(openDefault(), false, false)).list(null, null))).contains("keeps no memory");
    }

    @Test
    void inTheOpenDefaultNamespaceWithSignInEachUserSeesOnlyTheirOwnEntries() throws Exception {
        UserMemoryAdminUiService signedIn = service(openDefault(), true);
        Agent secretary = agent("secretary", "agent");
        MemoryEntry alices = memory.write(NewMemory.of(ALICE, "travel", MemoryType.PROJECT, "Egencia")
                .withAgentId(secretary.id()).withContent("c")).entry();
        MemoryEntry bobs = memory.write(NewMemory.of(BOB, "hotel", MemoryType.PROJECT, "Marriott")
                .withAgentId(secretary.id()).withContent("c")).entry();

        caller.set(ALICE);
        assertThat(json(signedIn.list(null, null))).contains("Egencia", "only your own").doesNotContain("Marriott");
        assertThat(json(signedIn.agentTab(secretary.id(), secretary.tools()).orElseThrow()))
                .contains("Egencia").doesNotContain("Marriott");
        assertThat(json(signedIn.detail(Row.of(bobs).id()))).contains("Not found").doesNotContain("Marriott");
        assertThat(json(signedIn.delete(Row.of(bobs).id(), null))).contains("Not found");
        assertThat(memory.list(BOB)).as("Bob's entry is untouched").hasSize(1);

        caller.set(BOB);
        assertThat(json(signedIn.list(null, null))).contains("Marriott").doesNotContain("Egencia");
        assertThat(json(signedIn.delete(Row.of(alices).id(), null))).contains("Not found");
        assertThat(json(signedIn.delete(Row.of(bobs).id(), null))).contains("Memory deleted");
    }

    @Test
    void onceTheDefaultNamespaceNamesItsAdminsAnAdminSeesEveryUsersEntriesAgain() throws Exception {
        Email carols = openDefault().actor(CAROL).email();
        UserMemoryAdminUiService signedIn = service(new DefaultNamespaceService(new InMemoryNamespaceRepository(),
                Namespace.DEFAULT, Clock.systemUTC(), List.of(), id -> Optional.empty(),
                DefaultNamespaceService.DEFAULT_EMAIL_DOMAIN, List.of(carols)), true);
        memory.write(NewMemory.of(ALICE, "role", MemoryType.USER, "Head of purchasing").withContent("c"));
        memory.write(NewMemory.of(BOB, "stack", MemoryType.PROJECT, "Java 21").withContent("c"));

        caller.set(CAROL);

        assertThat(json(signedIn.list(null, null))).contains("Head of purchasing", "Java 21")
                .doesNotContain("only your own");
    }

    private UserMemoryAdminUiService service(NamespaceService namespaces, boolean authEnabled) {
        return new UserMemoryAdminUiService(runtime(namespaces, authEnabled, true));
    }

    private static DefaultNamespaceService openDefault() {
        return new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT);
    }

    /**
     * The runtime of the caller in the default namespace, with the installation's access rules: without sign-in the
     * open default namespace's users oversee. It knows no agents, and keeps the memory only if {@code withMemory}.
     */
    private LocalManagementRuntime runtime(NamespaceService namespaces, boolean authEnabled, boolean withMemory) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(NamespaceService.class, () -> namespaces);
        registry.provide(ScopeSupplier.class, () -> () -> Scope.of(Namespace.DEFAULT, caller.get()));
        if (withMemory) {
            registry.provide(UserMemoryService.class, () -> memory);
        }
        registry.set(ai.mindconnect.namespace.access.plugin.AccessPlugin.OPEN_DEFAULT_NAMESPACE_OVERSEERS, !authEnabled);
        registry.install(new ai.mindconnect.namespace.access.plugin.AccessPlugin());
        registry.start();
        LocalManagementRuntime runtime = RegistryRuntime.over(registry);
        return (LocalManagementRuntime) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {LocalManagementRuntime.class}, (proxy, method, args) ->
                        method.getName().equals("agentManagement") ? null : method.invoke(runtime, args));
    }

    private static String json(Object node) throws Exception {
        return new ObjectMapper().findAndRegisterModules().writeValueAsString(node);
    }
}
