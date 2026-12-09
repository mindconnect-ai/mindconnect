package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.RepositoryAgentManagement;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.adminui.service.NoSessionManagement;
import ai.mindconnect.chatui.ui.component.ToolPickerComponent;
import ai.mindconnect.chatui.ui.component.ToolPickerComponent.ToolState;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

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
class AgentToolPickerUiControllerTest {

    private static final UserId ALICE = UserId.of("alice");

    private final ObjectMapper json = new ObjectMapper();
    private AgentManagement agents;
    private ManagedAgent scout;
    private AgentToolPickerUiController controller;

    @BeforeEach
    void setUp() {
        agents = new RepositoryAgentManagement(new InMemoryAgentRepository(ScopeSupplier.fixed(new Namespace("test"))));
        scout = agents.create(ManagedAgent.of(AgentDefinition.builder()
                .name("Scout")
                .description("A test agent")
                .instructions("prompt")
                .model("any")
                .maxRounds(5)
                .build()));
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
        var detail = new AgentDetailView(registry,
                new StaticListableBeanFactory().getBeanProvider(MemoryAdminUiController.class), mappers, tools);
        controller = new AgentToolPickerUiController(registry, tools, json, detail,
                new StaticListableBeanFactory().getBeanProvider(ai.mindconnect.chatui.ui.ChatConnections.class));
    }

    private String base() {
        return "/admin/api/agents/" + scout.id().value() + "/tools/picker";
    }

    private List<ToolBinding> bound() {
        return agents.findAgent(scout.id()).orElseThrow().definition().tools();
    }

    private void bind(ToolBinding... tools) {
        agents.update(scout.id(), agents.findAgent(scout.id()).orElseThrow().version(),
                a -> a.withDefinition(a.definition().toBuilder().toolBindings(List.of(tools)).build()));
    }

    @Test
    void theDialogOffersEveryRegistryToolWithSwitchesOnTheAgent() throws Exception {
        bind(ToolBinding.of("read_file"));

        String out = json.writeValueAsString(controller.toolPickerDialog(scout.id().value(), ALICE).getBody());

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
                controller.setTool(scout.id().value(), "bash", ToolState.ON, ALICE).getBody());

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

        controller.setTool(scout.id().value(), "web_search", ToolState.SEARCH, ALICE);

        assertThat(bound()).singleElement().satisfies(t -> {
            assertThat(t.deferred()).isTrue();
            assertThat(t.description()).contains("Search the web");
            assertThat(t.needsApproval()).isTrue();
            assertThat(t.overrides()).containsEntry("region", "de");
        });

        controller.setTool(scout.id().value(), "web_search", ToolState.OFF, ALICE);

        assertThat(bound()).isEmpty();
    }

    @Test
    void aGroupSwitchSetsEveryToolOfTheGroup() {
        bind(ToolBinding.of("web_search"));

        controller.setToolGroup(scout.id().value(), "files", ToolState.SEARCH, ALICE);

        assertThat(bound()).extracting(ToolBinding::name, ToolBinding::deferred)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("web_search", false),
                        org.assertj.core.groups.Tuple.tuple("bash", true),
                        org.assertj.core.groups.Tuple.tuple("read_file", true));
    }
}
