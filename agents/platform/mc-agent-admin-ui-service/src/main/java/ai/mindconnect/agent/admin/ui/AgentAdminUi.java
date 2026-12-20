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
import ai.mindconnect.agent.management.agent.AgentEditingService;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.skill.SkillEditingService;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.common.Facade;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;

/** Admin UI, agents part: the agent screens with their tools and memory, the skills and the tool catalog. */
@Facade
public final class AgentAdminUi {

    static final List<Class<?>> REQUIRED_SERVICES = List.of(ObjectMapper.class, JsonMapperFactory.class, ToolRegistry.class,
            AgentEditingService.class, SkillEditingService.class);

    private final AgentUiService agentUiService;
    private final AgentToolUiService agentToolUiService;
    private final AgentToolPickerUiService agentToolPickerUiService;
    private final AgentToolTestUiService agentToolTestUiService;
    private final UserMemoryAdminUiService userMemoryAdminUiService;
    private final SkillUiService skillUiService;
    private final ToolCatalogUiService toolCatalogUiService;

    public AgentAdminUi(AdminUiInput input, DefinitionAccess definitionAccess,
                        SessionOwnership ownership, ChatConnectionSource chatConnectionSource) {
        LocalManagementRuntime runtime = input.runtime();
        ObjectMapper objectMapper = runtime.get(ObjectMapper.class);
        JsonMapperFactory json = runtime.get(JsonMapperFactory.class);
        ToolRegistry toolRegistry = runtime.get(ToolRegistry.class);
        AgentEditingService agentEditingService = runtime.get(AgentEditingService.class);
        ToolTestService toolTestService = new ToolTestService(toolRegistry, json);
        this.userMemoryAdminUiService = new UserMemoryAdminUiService(runtime);
        AgentDetailLoader detail = new AgentDetailLoader(runtime, input.pluginTools(), userMemoryAdminUiService, json,
                toolRegistry, ownership);

        this.agentUiService = new AgentUiService(agentEditingService, input.llmConfigService(), objectMapper, runtime,
                detail, definitionAccess);
        this.agentToolUiService = new AgentToolUiService(agentEditingService, toolRegistry, objectMapper, detail, json);
        this.agentToolPickerUiService = new AgentToolPickerUiService(agentEditingService, toolRegistry, objectMapper,
                detail, chatConnectionSource);
        this.agentToolTestUiService = new AgentToolTestUiService(runtime, toolRegistry, toolTestService, json);
        this.skillUiService = new SkillUiService(
                runtime.get(SkillEditingService.class), definitionAccess);
        this.toolCatalogUiService = new ToolCatalogUiService(toolRegistry, toolTestService, runtime, json);
    }

    public List<Object> endpoints() {
        return List.of(agentUiService, agentToolUiService, agentToolPickerUiService, agentToolTestUiService,
                userMemoryAdminUiService, skillUiService, toolCatalogUiService);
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
