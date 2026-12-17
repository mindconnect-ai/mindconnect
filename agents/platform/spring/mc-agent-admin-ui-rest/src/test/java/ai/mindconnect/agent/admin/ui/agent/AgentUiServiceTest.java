package ai.mindconnect.agent.admin.ui.agent;

import ai.mindconnect.agent.admin.RegistryRuntime;
import ai.mindconnect.agent.admin.ui.common.TestAccess;
import ai.mindconnect.agent.admin.ui.memory.UserMemoryAdminUiService;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.agent.management.agent.DefaultAgentEditingService;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.agent.admin.LifecycleWithoutRuntime;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.scope.TenantScope;
import java.util.Optional;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.management.service.RepositoryAgentManagement;
import ai.mindconnect.agent.management.service.RepositorySessionManagement;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What the agent pages refuse: a name another agent has, and a session that is
 * not the caller's.
 */
class AgentUiServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-01T00:00:00Z");
    private static final AgentDefinition SCOUT =
            AgentDefinition.of("Scout", "any")
                    .withDescription("A test agent")
                    .withInstructions("prompt")
                    .withMaxRounds(5);
    private static final SessionId ALICES = SessionId.of("s1");

    private final ObjectMapper json = new ObjectMapper();
    private AgentManagement agents;
    private SessionManagement sessions;
    private ManagedAgent scout;
    private AgentUiService service;
    /** The namespace "test", alice its admin and bob a user of it; the forms work as {@link #caller}. */
    private final ai.mindconnect.namespace.port.in.NamespaceService namespaces =
            new ai.mindconnect.namespace.service.DefaultNamespaceService(
                    new ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository(), Namespace.DEFAULT);
    private UserId caller = UserId.of("alice");

    @BeforeEach
    void setUp() {
        ScopeSupplier namespace = ScopeSupplier.withHome(new Namespace("test"));
        var agentRepository = new InMemoryAgentRepository(namespace);
        var sessionRepository = new InMemorySessionRepository(namespace);
        var messages = new InMemorySessionMessageRepository(ScopeSupplier.withHome(new Namespace("test")),
                java.time.Clock.systemUTC());
        var store = new DefaultSessionStore(sessionRepository, messages);
        agents = new RepositoryAgentManagement(agentRepository);
        sessions = new RepositorySessionManagement(sessionRepository, store, agentRepository,
                SessionDirectoryPolicy.unrestricted(),
                LifecycleWithoutRuntime.over(sessionRepository), ScopeSupplier.local());
        scout = agents.create(ManagedAgent.of(SCOUT));
        store.insert(new Session(ALICES, UserId.of("alice"), Optional.empty(), SCOUT, Map.of(), NOW));

        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(AgentManagement.class, () -> agents);
        registry.provide(SessionManagement.class, () -> sessions);
        registry.provide(ScopeSupplier.class,
                () -> () -> ai.mindconnect.agent.scope.Scope.of(new Namespace("test"), caller));
        registry.provide(ai.mindconnect.agent.access.port.in.AccessGuard.class, RegistryRuntime::ownerWrites);
        registry.start();
        LocalManagementRuntime runtime = RegistryRuntime.over(registry);
        service = new AgentUiService(new DefaultAgentEditingService(registry),
                new ai.mindconnect.llm.management.service.DefaultLlmConfigService(new InMemoryLlmConfigRepository(
                        TenantScope.local()),
                                new ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository(
                                        TenantScope.local())), json,
                runtime,
                new AgentDetailLoader(runtime, List::of, new UserMemoryAdminUiService(runtime),
                        new JsonMapperFactory(List.of()), (binding, owner) -> Optional.empty(),
                        new SessionOwnership(runtime)),
                TestAccess.definitionAccess(namespaces,
                        () -> ai.mindconnect.agent.scope.Scope.of(new Namespace("test"), caller)));
        namespaces.create("test", null, UserId.of("alice"));
        namespaces.invite(new Namespace("test"), UserId.of("alice"), namespaces.address("bob"),
                ai.mindconnect.namespace.domain.NamespaceRole.USER);
        namespaces.changeAccess(new Namespace("test"), ns -> ns.withGroup("support",
                java.util.Set.of(ai.mindconnect.namespace.domain.Email.of("bob@local"))));
    }

    @Test
    void aManagerRestrictsTheAgentToAGroup_andTheReopenedFormShowsIt() throws Exception {
        String opened = json.writeValueAsString(service.editForm(scout.id().value()));
        assertThat(opened).contains("\"id\":\"access\"").contains("Everyone in the namespace")
                .contains("group:support").contains("user:bob@local");

        service.update(scout.id().value(), Map.of("name", "Scout", "access", "SELECTED",
                "accessWho", List.of("group:support")), user("alice"));

        assertThat(namespaces.findNamespace(new Namespace("test")).orElseThrow().grants())
                .singleElement().satisfies(grant -> {
                    assertThat(grant.name()).isEqualTo("Scout");
                    assertThat(grant.grantees()).containsExactly("group:support");
                });
        var form = (ai.mindconnect.ui.model.UiStack) service.editForm(scout.id().value()).getNode();
        var fields = ((ai.mindconnect.ui.model.UiForm) form.getChildren().get(1)).getFields();
        assertThat(fields).filteredOn(field -> field.getId().equals("access"))
                .singleElement().extracting(ai.mindconnect.ui.model.UiField::getValue).isEqualTo("SELECTED");
        assertThat(fields).filteredOn(field -> field.getId().equals("accessWho"))
                .singleElement().satisfies(field -> assertThat(field.selectedValues()).containsExactly("group:support"));

        service.update(scout.id().value(), Map.of("name", "Scout", "access", "EVERYONE"), user("alice"));
        assertThat(namespaces.findNamespace(new Namespace("test")).orElseThrow().grants()).isEmpty();
    }

    @Test
    void aNonManagerGetsNoAccessField_andAFormWithoutOneLeavesTheGrantsAlone() throws Exception {
        namespaces.changeAccess(new Namespace("test"), ns -> ns.withGrant(ai.mindconnect.namespace.domain.AccessGrant
                .of(ai.mindconnect.namespace.domain.AccessGrant.Kind.AGENT, "Scout", java.util.Set.of("group:support"))));
        caller = UserId.of("bob");

        String opened = json.writeValueAsString(service.editForm(scout.id().value()));
        assertThat(opened).doesNotContain("accessWho").doesNotContain("Everyone in the namespace");

        service.update(scout.id().value(), Map.of("name", "Scout"), user("bob"));
        assertThat(namespaces.findNamespace(new Namespace("test")).orElseThrow().grants()).hasSize(1);
        assertThatThrownBy(() -> service.update(scout.id().value(), Map.of("name", "Scout", "access", "EVERYONE"),
                user("bob"))).isInstanceOf(ai.mindconnect.agent.access.domain.AccessDeniedException.class);
        assertThat(namespaces.findNamespace(new Namespace("test")).orElseThrow().grants()).hasSize(1);
    }

    @Test
    void aNameAnotherAgentHasIsAnsweredWithAToastAndCreatesNothing() throws Exception {
        var response = service.create(Map.of("name", "Scout", "llmConfigName", "any"), user("alice"));

        assertThat(response).isInstanceOf(UiResponse.Patch.class);
        assertThat(json.writeValueAsString(((UiResponse.Patch) response).patch()))
                .contains("There is already an agent named 'Scout'");
        assertThat(agents.getAgents()).hasSize(1);
    }

    @Test
    void renamingAnAgentToATakenNameIsAnsweredWithAToastAndChangesNothing() throws Exception {
        ManagedAgent poet = agents.create(ManagedAgent.of(AgentDefinition.of("Poet", "any")
                .withMaxRounds(5)));

        Object response = service.update(poet.id().value(), Map.of("name", "Scout"), user("alice"));

        assertThat(json.writeValueAsString(response)).contains("There is already an agent named 'Scout'");
        assertThat(agents.findAgentById(poet.id())).get().extracting(a -> a.definition().name()).isEqualTo("Poet");
    }

    @Test
    void theAccessOfANewAgentIsSavedUnderTheNameItWasStoredUnder() {
        service.create(Map.of("name", "Poet", "llmConfigName", "any", "access", "SELECTED",
                "accessWho", List.of("group:support")), user("alice"));
        String stored = agents.getAgents().stream().map(agent -> agent.definition().name())
                .filter(name -> !name.equals("Scout")).findFirst().orElseThrow();

        assertThat(namespaces.findNamespace(new Namespace("test")).orElseThrow().grants())
                .singleElement().satisfies(grant -> {
                    assertThat(grant.name()).isEqualTo(stored);
                    assertThat(grant.grantees()).containsExactly("group:support");
                });
    }

    @Test
    void aNewAgentAndACopyAreSavedOnce_withTheirOwnIdInTheirDefinition() {
        service.create(Map.of("name", "Poet", "llmConfigName", "any"), user("alice"));
        ManagedAgent poet = agents.findAgentByName("Poet").orElseThrow();
        service.copy(scout.id().value());
        ManagedAgent copy = agents.findAgentByName("Scout-copy").orElseThrow();

        assertThat(poet.version()).isEqualTo(1);
        assertThat(poet.definition().metadata()).containsEntry(AgentDefinition.AGENT_ID, poet.id().value());
        assertThat(copy.version()).isEqualTo(1);
        assertThat(copy.definition().metadata()).containsEntry(AgentDefinition.AGENT_ID, copy.id().value());
    }

    @Test
    void theFormSwitchesOffThatOtherAgentsMayCallTheAgent_andOnAgain() {
        service.update(scout.id().value(), Map.of("name", "Scout", "callable", false), user("alice"));
        assertThat(agents.findAgentById(scout.id()).orElseThrow().definition().metadata())
                .containsEntry("callable", false);

        service.update(scout.id().value(), Map.of("name", "Scout", "callable", true), user("alice"));
        assertThat(agents.findAgentById(scout.id()).orElseThrow().definition().metadata())
                .doesNotContainKey("callable");
    }

    @Test
    void theFormSetsHowMuchOfAToolResultTheModelIsShown_andBlankIsTheDefaultAgain() {
        service.update(scout.id().value(), Map.of("name", "Scout", "maxToolResultChars", 5000), user("alice"));
        assertThat(agents.findAgentById(scout.id()).orElseThrow().definition().metadata())
                .containsEntry("maxResultChars", 5000);

        service.update(scout.id().value(), Map.of("name", "Scout", "maxToolResultChars", ""), user("alice"));
        assertThat(agents.findAgentById(scout.id()).orElseThrow().definition().metadata())
                .doesNotContainKey("maxResultChars");
    }

    @Test
    void someoneElsesSessionIsNotDeleted() {
        assertThatThrownBy(() -> service.deleteSession(scout.id().value(), ALICES.value(), user("bob")))
                .isInstanceOf(ai.mindconnect.common.DomainException.class)
                .extracting(e -> ((ai.mindconnect.common.DomainException) e).code()).isEqualTo("NOT_FOUND");
        assertThat(sessions.getSession(ALICES)).isNotNull();
    }

    @Test
    void theOwnerDeletesTheirSession() {
        assertThat(service.deleteSession(scout.id().value(), ALICES.value(), user("alice"))).isNotNull();
        assertThatThrownBy(() -> sessions.getSession(ALICES)).isInstanceOf(NotFoundException.class);
    }

    private static ai.mindconnect.agent.UserId user(String name) {
        return ai.mindconnect.agent.UserId.of(name);
    }
}
