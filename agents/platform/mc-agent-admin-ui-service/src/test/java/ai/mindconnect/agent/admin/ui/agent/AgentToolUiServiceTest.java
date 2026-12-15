package ai.mindconnect.agent.admin.ui.agent;

import ai.mindconnect.agent.admin.RegistryRuntime;
import ai.mindconnect.agent.admin.ui.memory.UserMemoryAdminUiService;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.agent.management.agent.DefaultAgentEditingService;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.service.RepositoryAgentManagement;
import ai.mindconnect.agent.admin.service.NoSessionManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.service.ToolPathConfinement;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.UiResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** A tool the agent cannot be saved with keeps the form, with a toast that says why. */
class AgentToolUiServiceTest {

    private static final Path AREA = Path.of("/data/test").toAbsolutePath();

    private final ObjectMapper json = new ObjectMapper();
    private final AgentManagement agents =
            new RepositoryAgentManagement(new InMemoryAgentRepository(ScopeSupplier.local()));
    private final ManagedAgent scout = agents.create(ManagedAgent.of(AgentDefinition.of("Scout", "any")));
    private final AgentToolUiService service;

    AgentToolUiServiceTest() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(AgentManagement.class, () -> agents);
        registry.provide(SessionManagement.class, NoSessionManagement::new);
        registry.provide(ToolPathConfinement.class, () -> new ToolPathConfinement(() -> AREA));
        registry.start();
        ToolRegistry noTools = (binding, owner) -> Optional.empty();
        var mappers = new JsonMapperFactory(List.of());
        LocalManagementRuntime runtime = RegistryRuntime.over(registry);
        service = new AgentToolUiService(new DefaultAgentEditingService(registry), noTools, json,
                new AgentDetailLoader(runtime, List::of, new UserMemoryAdminUiService(runtime), mappers, noTools,
                        new SessionOwnership(runtime)), mappers);
    }

    private UiResponse add(String name, String overrides) {
        return service.addTool(scout.id().value(), Map.of("builtinName", name, "overrides", overrides),
                UserId.of("alice"));
    }

    @Test
    void aPathOutsideTheNamespacesDirectoryIsAnsweredWithAToastAndSavesNothing() throws Exception {
        UiResponse response = add("file_read", "{\"baseDir\": \"/\"}");

        assertThat(response).isInstanceOf(UiResponse.Patch.class);
        assertThat(json.writeValueAsString(((UiResponse.Patch) response).patch()))
                .contains("Tool not saved", "must name a directory inside this namespace's own");
        assertThat(agents.findAgentById(scout.id()).orElseThrow().definition().tools()).isEmpty();
    }

    @Test
    void aSecondToolOfOneNameIsAnsweredWithAToast() throws Exception {
        assertThat(add("bash", "")).isInstanceOf(UiResponse.Page.class);

        UiResponse response = add("bash", "");

        assertThat(json.writeValueAsString(((UiResponse.Patch) response).patch())).contains("Two tools are named 'bash'");
        assertThat(agents.findAgentById(scout.id()).orElseThrow().definition().tools()).hasSize(1);
    }
}
