package ai.mindconnect.agent.api.service.usertool;

import java.util.Map;

import ai.mindconnect.user.domain.UserTool;

/**
 * What a caller says about a tool of their own, to add it and to change it: a change replaces all of it, so a
 * field left out is cleared. {@code toolName} counts when the tool is added and is ignored afterwards.
 */
public record UserToolEdit(String toolName, String alias, String description, Map<String, Object> params,
                           Boolean enabled, Boolean needsApproval, Map<String, UserTool.Member> members) {
}
