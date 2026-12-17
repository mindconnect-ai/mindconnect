package ai.mindconnect.agent.management.port.in;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.domain.UserTool;
import ai.mindconnect.user.domain.UserToolChange;
import ai.mindconnect.user.domain.UserToolId;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * The tools the scope's user keeps in their own account, as {@link ManagementRuntime#ownToolService()}
 * hands them out: each method is the {@link UserToolService}'s of the same name, for the user of the
 * scope — the rules there hold here too.
 *
 * <p>Every method throws {@link IllegalStateException} if the scope has no user.
 */
public interface OwnToolService {

    /** As {@link UserToolService#getUserTools}: everything the user keeps, by the name it appears under. */
    List<UserTool> getUserTools();

    /** As {@link UserToolService#getUserTools} with the agent: what applies when the user chats with {@code agentId}. */
    List<UserTool> getUserTools(AgentId agentId);

    /** As {@link UserToolService#findUserTool}. */
    Optional<UserTool> findUserTool(UserToolId id);

    /**
     * As {@link UserToolService#create}: adds a tool to the user's account, switched on.
     *
     * @throws IllegalArgumentException when the name it appears under is already taken
     */
    UserTool create(NewUserTool tool);

    /**
     * As {@link UserToolService#update}.
     *
     * @throws NotFoundException when the id is not the user's
     * @throws IllegalArgumentException when the name it would appear under is already taken
     */
    UserTool update(UserToolId id, UserToolChange change);

    /**
     * As {@link UserToolService#updateMembers}.
     *
     * @throws NotFoundException when the id is not the user's
     */
    UserTool updateMembers(UserToolId id, Map<String, UserTool.Member> members);

    /**
     * As {@link UserToolService#delete}.
     *
     * @throws NotFoundException when the id is not the user's
     */
    void delete(UserToolId id);

    /**
     * As {@link UserToolService#setEnabled}.
     *
     * @throws NotFoundException when the id is not the user's
     */
    UserTool setEnabled(UserToolId id, boolean enabled);
}
