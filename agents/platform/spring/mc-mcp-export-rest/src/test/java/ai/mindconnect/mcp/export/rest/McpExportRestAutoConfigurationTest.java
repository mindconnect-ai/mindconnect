package ai.mindconnect.mcp.export.rest;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.tool.annotation.MethodToolResolver;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.mcp.export.adapter.jsonrpc.McpExportJsonRpcAdapter;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportWorkspace;
import ai.mindconnect.mcp.export.port.out.McpExportRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * With the module on the classpath the runtime a Spring application builds serves its exports: a tool
 * of the application is listed and run over MCP messages, and one a rule of the application makes
 * ask is not there.
 */
class McpExportRestAutoConfigurationTest {

    private static final UserId ADA = UserId.of("ada");

    @TempDir
    Path dataDirectory;

    static class Office {
        @ToolMethod("Says the text back.")
        String echo(@ToolParameter("the text") String text) {
            return text;
        }

        @ToolMethod("Sends a letter.")
        String send(@ToolParameter("the text") String text) {
            return "sent";
        }
    }

    private static Tool tool(String name) {
        return MethodToolResolver.of(new Office()).resolve(name).orElseThrow();
    }

    @Test
    void the_runtimes_tools_are_listed_and_run_over_mcp_messages() {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class, McpExportRestAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.persistence=memory")
                .withBean(ScopeSupplier.class, () -> ScopeSupplier.withHome(new Namespace("test")))
                .withBean(JsonMapperCustomizer.class, () -> mapper -> mapper.addModule(new JavaTimeModule()))
                .withBean("testModel", Plugin.class, () -> Plugin.of("test-model", registry ->
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { })))
                .withBean("echo", Tool.class, () -> tool("echo"))
                .withBean("send", Tool.class, () -> tool("send"))
                .withBean(PermissionRule.class, () -> PermissionRule.ask("send"))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    context.getBean(PluginRegistry.class).get(McpExportRepository.class).save(new McpExportDefinition(
                            "office", "Office tools.", List.of(ToolBinding.of("echo"), ToolBinding.of("send")),
                            McpExportWorkspace.NONE));
                    McpExportJsonRpcAdapter adapter = context.getBean(McpExportJsonRpcAdapter.class);

                    Map<String, Object> listed = adapter.answer("office", ADA,
                            Map.of("jsonrpc", "2.0", "id", 1, "method", "tools/list")).orElseThrow();
                    Map<String, Object> called = adapter.answer("office", ADA, Map.of("jsonrpc", "2.0", "id", 2,
                            "method", "tools/call", "params", Map.of("name", "echo", "arguments", Map.of("text", "hi"))))
                            .orElseThrow();

                    assertThat(listed.get("result")).asString().contains("name=echo").doesNotContain("name=send");
                    assertThat(called.get("result")).isEqualTo(
                            Map.of("content", List.of(Map.of("type", "text", "text", "hi")), "isError", false));
                    assertThat(context).hasSingleBean(McpExportController.class);
                });
    }

    @Test
    void an_export_with_a_workspace_works_in_the_namespaces_folder_where_no_tool_is_confined() {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class, McpExportRestAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.persistence=memory")
                .withBean(ScopeSupplier.class, () -> ScopeSupplier.withHome(new Namespace("test")))
                .withBean(JsonMapperCustomizer.class, () -> mapper -> mapper.addModule(new JavaTimeModule()))
                .withBean("testModel", Plugin.class, () -> Plugin.of("test-model", registry ->
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { })))
                .withBean("echo", Tool.class, () -> tool("echo"))
                .run(context -> {
                    context.getBean(PluginRegistry.class).get(McpExportRepository.class).save(new McpExportDefinition(
                            "office", "Office tools.", List.of(ToolBinding.of("echo")), McpExportWorkspace.SHARED));

                    Map<String, Object> listed = context.getBean(McpExportJsonRpcAdapter.class).answer("office", ADA,
                            Map.of("jsonrpc", "2.0", "id", 1, "method", "tools/list")).orElseThrow();

                    assertThat(listed.get("result")).asString().contains("name=echo");
                    assertThat(dataDirectory.resolve("test/mcp-exports/office/shared")).isDirectory();
                });
    }
}
