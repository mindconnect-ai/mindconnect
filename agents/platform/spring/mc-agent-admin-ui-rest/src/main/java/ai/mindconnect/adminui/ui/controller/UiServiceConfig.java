package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.AccessRoutes;
import ai.mindconnect.adminui.ui.service.AccessUiService;
import ai.mindconnect.adminui.ui.service.AgentDetailView;
import ai.mindconnect.adminui.ui.service.AgentUiService;
import ai.mindconnect.adminui.ui.service.DefinitionAccess;
import ai.mindconnect.adminui.ui.service.MemoryAdminUiService;
import ai.mindconnect.adminui.ui.service.NamespaceGroupUiService;
import ai.mindconnect.adminui.ui.service.SkillUiService;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.session.directory.UserSkillDirectory;
import ai.mindconnect.agent.tools.usermemory.UserMemoryService;
import ai.mindconnect.agentrest.auth.CurrentUsers;
import ai.mindconnect.agentrest.auth.Oversight;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.mcp.gateway.domain.McpServerAccessDialog;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.workflow.admin.ui.WorkflowAccessDialog;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;

/** Makes the UI services the screens' controllers delegate to; optional beans are looked up at each use. */
@Configuration
public class UiServiceConfig {

    @Bean
    DefinitionAccess definitionAccess(ScopedManagement management, NamespaceService namespaceService,
                                      ScopeSupplier scope) {
        return new DefinitionAccess(management, namespaceService, scope);
    }

    @Bean
    AgentDetailView agentDetailView(PluginRegistry registry, ObjectProvider<MemoryAdminUiService> memory,
                                    JsonMapperFactory json, ToolRegistry toolRegistry) {
        return new AgentDetailView(registry, () -> Optional.ofNullable(memory.getIfAvailable()), json, toolRegistry);
    }

    @Bean
    AccessUiService accessUiService(DefinitionAccess access) {
        return new AccessUiService(access);
    }

    /** Tells the MCP servers' screen, a module of its own, to offer the access dialog, and where it opens. */
    @Bean
    public static McpServerAccessDialog mcpServerAccessDialog() {
        return new McpServerAccessDialog(AccessRoutes.API + "/mcp-servers");
    }

    /** Tells the workflows' screens, a module of their own, to offer the access dialog, and where it opens. */
    @Bean
    public static WorkflowAccessDialog workflowAccessDialog() {
        return new WorkflowAccessDialog(AccessRoutes.API + "/workflows");
    }

    @Bean
    NamespaceGroupUiService namespaceGroupUiService(ManagementRuntime runtime, NamespaceService namespaceService,
                                                    ScopeSupplier scope) {
        return new NamespaceGroupUiService(runtime, namespaceService, scope);
    }

    @Bean
    AgentUiService agentUiService(PluginRegistry registry, LlmConfigService llmConfigService, ObjectMapper objectMapper,
                                  ObjectProvider<SkillRepository> skillRepository, AgentDetailView detail,
                                  DefinitionAccess access) {
        return new AgentUiService(registry, llmConfigService, objectMapper,
                () -> Optional.ofNullable(skillRepository.getIfAvailable()), detail, access);
    }

    @Bean
    SkillUiService skillUiService(ObjectProvider<SkillRepository> repository, UserSkillDirectory userSkillDirectory,
                                  DefinitionAccess access) {
        return new SkillUiService(() -> Optional.ofNullable(repository.getIfAvailable()), userSkillDirectory, access);
    }

    /** The memory and the agents are found once, in the runtime's registry if there is one. */
    @Bean
    MemoryAdminUiService memoryAdminUiService(ObjectProvider<PluginRegistry> registry, Oversight oversight,
                                              CurrentUsers currentUsers) {
        Optional<PluginRegistry> found = registry.stream().findFirst();
        Optional<UserMemoryService> memory = found.flatMap(plugins -> plugins.find(UserMemoryService.class));
        Optional<AgentManagement> agentManagement = found.flatMap(plugins -> plugins.find(AgentManagement.class));
        return new MemoryAdminUiService(() -> memory, () -> agentManagement, oversight, currentUsers::current);
    }
}
