package ai.mindconnect.agent.tools.usermemory;

import java.util.Map;

import ai.mindconnect.agent.tool.port.out.ServiceToolFactory;

/** What the memory tools' factories share: the service, the group and the reach a binding chooses. */
abstract class MemoryToolFactory extends ServiceToolFactory<UserMemoryService> {

    MemoryToolFactory() {
        super(UserMemoryService.class, "UserMemoryPlugin");
    }

    @Override
    public String group() { return MemoryReadTool.GROUP; }

    /** Which memory the tool works on — the user's own, this agent's, or both; see {@link MemoryReach}. */
    @Override
    public Map<String, Object> overridesSchema() { return MemoryReach.overridesSchema(); }
}
