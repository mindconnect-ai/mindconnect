package ai.mindconnect.user.domain;

import ai.mindconnect.agent.AgentId;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * What a user asks to add to their tool account; only the tool's name is
 * required. Not stored: {@code UserToolService.add}
 * turns it into a {@link UserTool}.
 *
 * <pre>{@code
 * userTools.add(user, NewUserTool.of("group:mcp/orders")
 *         .withAgentId(agentId).withAlias("orders").withNeedsApproval(true));
 * }</pre>
 *
 * @param toolName      the registry name it refers to
 * @param agentId       only for this agent; empty for every one they chat with
 * @param alias         the name it appears under; empty uses the tool's own name,
 *                      which makes this a change to the agent's binding rather
 *                      than an extra tool
 * @param description   what the model is told about it; empty inherits
 * @param params        the parameters it fixes, by parameter name
 * @param needsApproval true asks before every call; false and empty both say nothing
 * @param members       for a set row: which of its tools are in, and which ask first
 */
public record NewUserTool(
        String toolName,
        Optional<AgentId> agentId,
        Optional<String> alias,
        Optional<String> description,
        Map<String, Object> params,
        Optional<Boolean> needsApproval,
        Map<String, UserTool.Member> members
) {

    public NewUserTool {
        if (toolName == null || toolName.isBlank()) {
            throw new IllegalArgumentException("A user tool needs the name of a tool");
        }
        params = params == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(params));
        members = members == null ? Map.of() : Map.copyOf(members);
    }

    /** A new user tool for {@code toolName}, for every agent, under its own name, asking nothing. */
    public static NewUserTool of(String toolName) {
        return new NewUserTool(toolName, Optional.empty(), Optional.empty(), Optional.empty(), Map.of(),
                Optional.empty(), Map.of());
    }

    /** Only for {@code agentId}; {@code null} applies it to every agent. */
    public NewUserTool withAgentId(AgentId agentId) {
        return new NewUserTool(toolName, Optional.ofNullable(agentId), alias, description, params, needsApproval, members);
    }

    /** The name it appears under; {@code null} uses the tool's own name. */
    public NewUserTool withAlias(String alias) {
        return new NewUserTool(toolName, agentId, Optional.ofNullable(alias), description, params, needsApproval, members);
    }

    /** What the model is told about it; {@code null} inherits. */
    public NewUserTool withDescription(String description) {
        return new NewUserTool(toolName, agentId, alias, Optional.ofNullable(description), params, needsApproval,
                members);
    }

    public NewUserTool withParams(Map<String, Object> params) {
        return new NewUserTool(toolName, agentId, alias, description, params, needsApproval, members);
    }

    /** {@code true} asks before every call; {@code false} and {@code null} say nothing. */
    public NewUserTool withNeedsApproval(Boolean needsApproval) {
        return new NewUserTool(toolName, agentId, alias, description, params, Optional.ofNullable(needsApproval),
                members);
    }

    public NewUserTool withMembers(Map<String, UserTool.Member> members) {
        return new NewUserTool(toolName, agentId, alias, description, params, needsApproval, members);
    }
}
