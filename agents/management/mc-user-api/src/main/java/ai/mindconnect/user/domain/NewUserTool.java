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
 * userTools.add(user, NewUserTool.builder("group:mcp/orders")
 *         .forAgent(agentId).alias("orders").needsApproval(true).build());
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

    /** Starts a new user tool for {@code toolName}; everything else is optional. */
    public static Builder builder(String toolName) {
        return new Builder(toolName);
    }

    /** Collects the optional values of a {@link NewUserTool}. */
    public static final class Builder {

        private final String toolName;
        private AgentId agentId;
        private String alias;
        private String description;
        private Map<String, Object> params = Map.of();
        private Boolean needsApproval;
        private Map<String, UserTool.Member> members = Map.of();

        private Builder(String toolName) {
            this.toolName = toolName;
        }

        /** Only for {@code agentId}; without it the tool applies to every agent. */
        public Builder forAgent(AgentId agentId) {
            this.agentId = agentId;
            return this;
        }

        /** The name it appears under; {@code null} or never set uses the tool's own name. */
        public Builder alias(String alias) {
            this.alias = alias;
            return this;
        }

        /** What the model is told about it; {@code null} or never set inherits. */
        public Builder description(String description) {
            this.description = description;
            return this;
        }

        public Builder params(Map<String, Object> params) {
            this.params = params;
            return this;
        }

        /** {@code true} asks before every call; {@code false}, {@code null} or never set say nothing. */
        public Builder needsApproval(Boolean needsApproval) {
            this.needsApproval = needsApproval;
            return this;
        }

        public Builder members(Map<String, UserTool.Member> members) {
            this.members = members;
            return this;
        }

        public NewUserTool build() {
            return new NewUserTool(toolName, Optional.ofNullable(agentId), Optional.ofNullable(alias),
                    Optional.ofNullable(description), params, Optional.ofNullable(needsApproval), members);
        }
    }
}
