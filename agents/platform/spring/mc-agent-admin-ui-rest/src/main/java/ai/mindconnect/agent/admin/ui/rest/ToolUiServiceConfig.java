package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.api.service.ToolTestService;
import ai.mindconnect.agent.admin.ui.agent.AgentDetailLoader;
import ai.mindconnect.agent.admin.ui.agent.AgentToolPickerUiService;
import ai.mindconnect.agent.admin.ui.agent.AgentToolTestUiService;
import ai.mindconnect.agent.admin.ui.agent.AgentToolUiService;
import ai.mindconnect.agent.admin.ui.tool.ToolCatalogUiService;
import ai.mindconnect.agent.api.service.AgentService;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;

/**
 * Admin UI tools: makes the UI services of the tool catalog, an agent's tools, their test and the
 * picker; optional beans are looked up at each use.
 */
@Configuration
public class ToolUiServiceConfig {

    @Bean
    AgentToolUiService agentToolUiService(AgentService agentService, ToolRegistry toolRegistry,
                                          ObjectMapper objectMapper, AgentDetailLoader detail, JsonMapperFactory json) {
        return new AgentToolUiService(agentService, toolRegistry, objectMapper, detail, json);
    }

    @Bean
    AgentToolTestUiService agentToolTestUiService(PluginRegistry registry, ToolRegistry toolRegistry,
                                                  ToolTestService toolTestService, JsonMapperFactory json) {
        return new AgentToolTestUiService(registry, toolRegistry, toolTestService, json);
    }

    @Bean
    AgentToolPickerUiService agentToolPickerUiService(AgentService agentService, ToolRegistry toolRegistry,
                                                      ObjectMapper objectMapper, AgentDetailLoader detail,
                                                      ObjectProvider<ChatConnectionSource> connections) {
        return new AgentToolPickerUiService(agentService, toolRegistry, objectMapper, detail,
                () -> Optional.ofNullable(connections.getIfAvailable()));
    }

    @Bean
    ToolCatalogUiService toolCatalogUiService(ToolRegistry toolRegistry, ToolTestService toolTestService,
                                              ObjectProvider<McpRegistryAdmin> mcpRegistryAdmin,
                                              ObjectProvider<ToolRepository> toolRepository, JsonMapperFactory json) {
        return new ToolCatalogUiService(toolRegistry, toolTestService,
                () -> Optional.ofNullable(mcpRegistryAdmin.getIfAvailable()),
                () -> Optional.ofNullable(toolRepository.getIfAvailable()), json);
    }
}
