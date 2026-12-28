package ai.mindconnect.mcp.export.admin.ui.rest;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.agent.admin.ui.AdminEndpointContribution;
import ai.mindconnect.agent.admin.ui.shell.AdminMenuContribution;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.mcp.export.admin.ui.McpExportUiService;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportWorkspace;
import ai.mindconnect.mcp.export.port.out.McpExportRepository;
import ai.mindconnect.mcp.export.rest.McpExportRestAutoConfiguration;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * In a Spring application that serves MCP exports the admin UI gets their screen and its menu entry,
 * and what the screen saves is there for an application started anew on the same data directory.
 */
class McpExportAdminAutoConfigurationTest {

    @TempDir
    Path dataDirectory;

    private WebApplicationContextRunner application() {
        return new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class,
                        McpExportRestAutoConfiguration.class, McpExportAdminAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.persistence=file")
                .withBean(ScopeSupplier.class, () -> ScopeSupplier.withHome(new Namespace("test")))
                .withBean(JsonMapperCustomizer.class, () -> mapper -> mapper.addModule(new JavaTimeModule()))
                .withBean("testModel", Plugin.class, () -> Plugin.of("test-model", registry ->
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { })));
    }

    @Test
    void an_export_saved_on_the_screen_is_there_for_an_application_started_anew() {
        application().run(context -> {
            assertThat(context).hasNotFailed();
            McpExportUiService screen = (McpExportUiService) context.getBean(AdminEndpointContribution.class)
                    .endpoints(null).getFirst();
            screen.save(Map.of("name", "office", "description", "Office tools.", "tools", List.of("bash"),
                    "workspace", "SHARED"));
        });

        application().run(context -> assertThat(context.getBean(PluginRegistry.class).get(McpExportRepository.class)
                .findAll()).containsExactly(new McpExportDefinition("office", "Office tools.",
                        List.of(ToolBinding.of("bash")), McpExportWorkspace.SHARED)));
        assertThat(dataDirectory.resolve("test/system/mcp-exports/office.json")).isRegularFile();
    }

    @Test
    void the_menu_entry_joins_the_tools_for_who_shapes_the_namespace_and_nobody_else() {
        application().run(context -> {
            AdminMenuContribution menu = context.getBean(AdminMenuContribution.class);

            assertThat(menu.entries(false)).isEmpty();
            assertThat(menu.entries(true)).singleElement().satisfies(group -> {
                assertThat(group.id()).isEqualTo("nav-group-tools");
                assertThat(group.children()).extracting(AdminMenuContribution.Entry::href).containsExactly("/mcp-exports");
            });
        });
    }
}
