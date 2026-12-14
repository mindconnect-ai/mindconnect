package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.admin.tool.ToolTestService;
import ai.mindconnect.agent.admin.ui.agent.AgentDetailLoader;
import ai.mindconnect.agent.admin.ui.agent.AgentToolPickerUiService;
import ai.mindconnect.agent.admin.ui.agent.AgentToolTestUiService;
import ai.mindconnect.agent.admin.ui.agent.AgentToolUiService;
import ai.mindconnect.agent.admin.ui.agent.AgentUiService;
import ai.mindconnect.agent.admin.ui.common.DefinitionAccess;
import ai.mindconnect.agent.admin.ui.memory.UserMemoryAdminUiService;
import ai.mindconnect.agent.admin.ui.skill.SkillUiService;
import ai.mindconnect.agent.admin.ui.tool.ToolCatalogUiService;
import ai.mindconnect.agent.api.service.agent.AgentEditingService;
import ai.mindconnect.agent.api.service.auth.CallerAccess;
import ai.mindconnect.agent.api.service.skill.SkillEditingService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.common.Facade;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Admin UI, agents part: the agent screens with their tools and memory, the skills and the tool catalog. */
@Facade
public final class AgentAdminUi {

    private final AgentUiService agentUiService;
    private final AgentToolUiService agentToolUiService;
    private final AgentToolPickerUiService agentToolPickerUiService;
    private final AgentToolTestUiService agentToolTestUiService;
    private final UserMemoryAdminUiService userMemoryAdminUiService;
    private final SkillUiService skillUiService;
    private final ToolCatalogUiService toolCatalogUiService;

    public AgentAdminUi(AdminUiInput input, DefinitionAccess definitionAccess, CallerAccess callerAccess,
                        SessionOwnership ownership, ChatConnectionSource chatConnectionSource) {
        ManagementRuntime runtime = input.runtime();
        ObjectMapper objectMapper = runtime.get(ObjectMapper.class);
        JsonMapperFactory json = runtime.get(JsonMapperFactory.class);
        ToolRegistry toolRegistry = runtime.get(ToolRegistry.class);
        Supplier<Set<String>> offeredPluginTools = () -> input.pluginTools().get().stream()
                .filter(tool -> !tool.bindable()).map(PluginTool::name).collect(Collectors.toUnmodifiableSet());

        AgentEditingService agentEditingService = new AgentEditingService(runtime, offeredPluginTools);
        ToolTestService toolTestService = new ToolTestService(toolRegistry, json);
        this.userMemoryAdminUiService = new UserMemoryAdminUiService(runtime, callerAccess, input.currentCaller());
        AgentDetailLoader detail = new AgentDetailLoader(runtime, input.pluginTools(), userMemoryAdminUiService, json,
                toolRegistry, ownership);

        this.agentUiService = new AgentUiService(agentEditingService, input.llmConfigService(), objectMapper, runtime,
                detail, definitionAccess);
        this.agentToolUiService = new AgentToolUiService(agentEditingService, toolRegistry, objectMapper, detail, json);
        this.agentToolPickerUiService = new AgentToolPickerUiService(agentEditingService, toolRegistry, objectMapper,
                detail, chatConnectionSource);
        this.agentToolTestUiService = new AgentToolTestUiService(runtime, toolRegistry, toolTestService, json);
        this.skillUiService = new SkillUiService(
                new SkillEditingService(runtime.get(SkillRepository.class), runtime), definitionAccess);
        this.toolCatalogUiService = new ToolCatalogUiService(toolRegistry, toolTestService, runtime, json);
    }

    public AgentUiService agentUiService() {
        return agentUiService;
    }

    public AgentToolUiService agentToolUiService() {
        return agentToolUiService;
    }

    public AgentToolPickerUiService agentToolPickerUiService() {
        return agentToolPickerUiService;
    }

    public AgentToolTestUiService agentToolTestUiService() {
        return agentToolTestUiService;
    }

    public UserMemoryAdminUiService userMemoryAdminUiService() {
        return userMemoryAdminUiService;
    }

    public SkillUiService skillUiService() {
        return skillUiService;
    }

    public ToolCatalogUiService toolCatalogUiService() {
        return toolCatalogUiService;
    }
}
