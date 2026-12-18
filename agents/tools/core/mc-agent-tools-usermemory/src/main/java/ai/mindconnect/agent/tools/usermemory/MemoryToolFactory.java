package ai.mindconnect.agent.tools.usermemory;

import java.util.Optional;

import ai.mindconnect.schema.Schema;

import ai.mindconnect.agent.tool.port.out.ServiceToolProvider;

/** What the memory tools' providers share: the service, the group and the reach a binding chooses. */
abstract class MemoryToolFactory extends ServiceToolProvider<UserMemoryService> {

    MemoryToolFactory() {
        super(UserMemoryService.class, "UserMemoryPlugin");
    }

    @Override
    public String group() { return MemoryReadTool.GROUP; }

    /** Which memory the tool works on — the user's own, this agent's, or both; see {@link MemoryReach}. */
    @Override
    public Optional<Schema> overridesSchema(String toolName) { return Optional.of(MemoryReach.overridesSchema()); }
}
