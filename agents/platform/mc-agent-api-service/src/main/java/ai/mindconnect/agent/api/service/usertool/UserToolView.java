package ai.mindconnect.agent.api.service.usertool;

import java.time.Instant;
import java.util.Map;

import ai.mindconnect.user.domain.UserTool;

/**
 * A tool a user added to their own chats, as the API answers it: {@code name} is what a model calls it, the
 * {@code alias} if it has one and the {@code toolName} else; a {@code toolName} that names a set stands for the
 * tools of that set, of which {@code members} lists those that deviate.
 */
public record UserToolView(String id, String name, String toolName, String alias, String description,
                           Map<String, Object> params, boolean enabled, boolean needsApproval,
                           Map<String, UserTool.Member> members, Instant createdAt, Instant updatedAt) {

    static UserToolView of(UserTool tool) {
        return new UserToolView(tool.id().value(), tool.effectiveName(), tool.toolName(), tool.alias(),
                tool.description(), tool.params(), tool.offered(), Boolean.TRUE.equals(tool.needsApproval()),
                tool.members(), tool.createdAt(), tool.updatedAt());
    }
}
