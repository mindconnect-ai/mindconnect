package ai.mindconnect.user.port.in;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.domain.UserTool;
import ai.mindconnect.user.domain.UserToolChange;
import ai.mindconnect.user.domain.UserToolId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What a user keeps in their own tool account: adding one, changing it,
 * taking it away.
 *
 * <p>Two rules live here because the UI is not the only caller:
 *
 * <ol>
 *   <li><b>A name is claimed once.</b> Two bindings that would appear to the
 *       model under one name are two tools with the same name, and the second
 *       would silently win. Adding such a name is refused with the reason.</li>
 *   <li><b>An approval is only ever tightened.</b> {@code needsApproval} is
 *       stored as {@code true} or as nothing; a user asking for <em>fewer</em>
 *       questions than their agent asks for is not a preference this layer
 *       carries.</li>
 * </ol>
 */
public interface UserToolService {

    /** Everything {@code userId} keeps, by the name it appears under. */
    List<UserTool> getUserTools(UserId userId);

    /** What applies when {@code userId} chats with {@code agentId}. */
    List<UserTool> getUserTools(UserId userId, AgentId agentId);

    Optional<UserTool> findUserTool(UserId userId, UserToolId id);

    /**
     * Adds a tool to {@code userId}'s account, switched on.
     *
     * <pre>{@code
     * userTools.create(user, NewUserTool.of("group:mcp/orders").withAlias("orders"));
     * }</pre>
     *
     * @throws IllegalArgumentException when the name it appears under is already taken
     */
    UserTool create(UserId userId, NewUserTool tool);

    /**
     * Changes one of {@code userId}'s own, replacing all five values of {@code change}.
     *
     * @throws ai.mindconnect.common.NotFoundException when the id is not theirs
     * @throws IllegalArgumentException when the name it would appear under is already taken
     */
    UserTool update(UserId userId, UserToolId id, UserToolChange change);

    /**
     * Sets a set row's members anew.
     *
     * @throws ai.mindconnect.common.NotFoundException when the id is not theirs
     */
    UserTool updateMembers(UserId userId, UserToolId id, Map<String, UserTool.Member> members);

    /**
     * Takes it out of the user's account.
     *
     * @throws ai.mindconnect.common.NotFoundException when the id is not theirs
     */
    void delete(UserId userId, UserToolId id);

    /**
     * Switches one of the user's own on or off without touching anything else.
     *
     * @throws ai.mindconnect.common.NotFoundException when the id is not theirs
     */
    UserTool setEnabled(UserId userId, UserToolId id, boolean enabled);
}
