package ai.mindconnect.agent.management.builder;

import java.util.Optional;

import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.schema.Schema;

/** A tool of the class path that no agent names: it reaches a session only as a user's own. */
public final class OrderStatusToolFactory implements ToolFactory {

    static final String NAME = "order_status";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Tool create(AgentTool agentTool, Optional<ToolCallScope> caller) {
        return Tool.of(NAME, "The status of an order.",
                Schema.object().prop("order", Schema.string()).require("order"), arguments -> "shipped");
    }
}
