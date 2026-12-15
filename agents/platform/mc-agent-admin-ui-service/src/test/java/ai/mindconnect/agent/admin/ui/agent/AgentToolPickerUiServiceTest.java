package ai.mindconnect.agent.admin.ui.agent;

import ai.mindconnect.agent.management.agent.DefaultAgentEditingService;
import ai.mindconnect.agent.admin.RegistryRuntime;
import ai.mindconnect.agent.admin.ui.memory.UserMemoryAdminUiService;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.service.RepositoryAgentManagement;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.admin.service.NoSessionManagement;
import ai.mindconnect.agent.ui.shared.ToolPickerComponent;
import ai.mindconnect.agent.ui.shared.ToolPickerComponent.ToolState;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * "Choose tools" on an agent's Tools tab: the chat's picker, writing the agent
 * definition. On binds a tool, Search binds it deferred, Off removes it; every
 * click saves and redraws the picker and the tool table in place.
 */
class AgentToolPickerUiServiceTest {

    private static final UserId ALICE = UserId.of("alice");

    private final ObjectMapper json = new ObjectMapper();
    private AgentManagement agents;
    private ManagedAgent scout;
    private AgentToolPickerUiService service;

    @BeforeEach
    void setUp() {
        agents = new RepositoryAgentManagement(new InMemoryAgentRepository(ScopeSupplier.withHome(new Namespace("test"))));
        scout = agents.create(ManagedAgent.of(AgentDefinition.of("Scout", "any")
                .withDescription("A test agent")
                .withInstructions("prompt")
                .withMaxRounds(5)));
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(AgentManagement.class, () -> agents);
        registry.provide(SessionManagement.class, NoSessionManagement::new);
        registry.start();
        ToolRegistry tools = new ToolRegistry() {
            @Override
            public Optional<Tool> resolve(ToolBinding binding, Optional<ToolCallScope> caller) {
                return Optional.empty();
            }

            @Override
            public Map<String, Set<String>> toolNamesByGroup() {
                return Map.of("files", Set.of("read_file", "bash"), "web", Set.of("web_search"));
            }

            @Override
            public String subgroupOf(String toolName) {
                return toolName.equals("web_search") ? "brave" : null;
            }
        };
        var mappers = new JsonMapperFactory(List.of());
        LocalManagementRuntime runtime = RegistryRuntime.over(registry);
        var detail = new AgentDetailLoader(runtime, List::of, new UserMemoryAdminUiService(runtime), mappers, tools,
                new SessionOwnership(runtime));
        service = new AgentToolPickerUiService(new DefaultAgentEditingService(registry), tools, json, detail,
                ChatConnectionSource.NONE);
    }

    private String base() {
        return "/admin/agents/" + scout.id().value() + "/tools/picker";
    }

    private List<ToolBinding> bound() {
        return agents.findAgentById(scout.id()).orElseThrow().definition().tools();
    }

    private void bind(ToolBinding... tools) {
        agents.update(scout.id(), agents.findAgentById(scout.id()).orElseThrow().version(),
                a -> a.withDefinition(a.definition().withToolBindings(List.of(tools))));
    }

    @Test
    void theDialogOffersEveryRegistryToolWithSwitchesOnTheAgent() throws Exception {
        bind(ToolBinding.of("read_file"));

        String out = json.writeValueAsString(service.toolPickerDialog(scout.id().value(), ALICE));

        assertThat(out)
                .contains("\"id\":\"tool-picker-dialog\"", "\"id\":\"" + ToolPickerComponent.BODY_ID + "\"")
                .contains("Tools · 1 on, 0 by search, 3 available", "\"description\":\"from brave\"")
                .contains("\"url\":\"" + base() + "?tool=read_file&state=SEARCH\"")
                .contains("\"url\":\"" + base() + "?tool=bash&state=ON\"")
                .contains("\"url\":\"" + base() + "/group?group=web&state=SEARCH\"")
                .doesNotContain("tool=read_file&state=ON");
    }

    @Test
    void onBindsANewToolAsTheEmptyAddFormWould_andRedrawsPickerAndTable() throws Exception {
        String out = json.writeValueAsString(
                service.setTool(scout.id().value(), "bash", ToolState.ON, ALICE));

        assertThat(bound()).singleElement().satisfies(t -> {
            assertThat(t.name()).isEqualTo("bash");
            assertThat(t.deferred()).isFalse();
            assertThat(t.needsApproval()).isFalse();
            assertThat(t.description()).isEmpty();
            assertThat(t.overrides()).isEmpty();
        });
        assertThat(out)
                .contains("\"id\":\"" + ToolPickerComponent.BODY_ID + "\"")
                .contains("\"id\":\"tool-table-" + scout.id().value() + "\"")
                .contains("\"title\":\"Tools (1)\"")
                .contains("Tools · 1 on, 0 by search, 3 available");
    }

    @Test
    void searchDefersABoundToolAndKeepsItsOtherSettings_offRemovesIt() {
        bind(ToolBinding.of("web_search").withDescription("Search the web").withNeedsApproval(true)
                .withOverrides(Map.of("region", "de")));

        service.setTool(scout.id().value(), "web_search", ToolState.SEARCH, ALICE);

        assertThat(bound()).singleElement().satisfies(t -> {
            assertThat(t.deferred()).isTrue();
            assertThat(t.description()).contains("Search the web");
            assertThat(t.needsApproval()).isTrue();
            assertThat(t.overrides()).containsEntry("region", "de");
        });

        service.setTool(scout.id().value(), "web_search", ToolState.OFF, ALICE);

        assertThat(bound()).isEmpty();
    }

    @Test
    void aGroupSwitchSetsEveryToolOfTheGroup() {
        bind(ToolBinding.of("web_search"));

        service.setToolGroup(scout.id().value(), "files", ToolState.SEARCH, ALICE);

        assertThat(bound()).extracting(ToolBinding::name, ToolBinding::deferred)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("web_search", false),
                        org.assertj.core.groups.Tuple.tuple("bash", true),
                        org.assertj.core.groups.Tuple.tuple("read_file", true));
    }
}
