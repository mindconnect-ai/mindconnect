package ai.mindconnect.user.port.in;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.user.domain.UserTool;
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
    List<UserTool> of(UserId userId);

    /** What applies when {@code userId} chats with {@code agentId}. */
    List<UserTool> forAgent(UserId userId, AgentId agentId);

    Optional<UserTool> find(UserId userId, UserToolId id);

    /**
     * Adds a tool to {@code userId}'s account.
     *
     * @param agentId only for this agent, or null for every one they chat with
     * @param alias   the name it appears under; null uses the tool's own name,
     *                which makes this a change to the agent's binding rather
     *                than an extra tool
     * @throws IllegalArgumentException when that name is already taken
     */
    UserTool add(UserId userId, AgentId agentId, String toolName, String alias,
                        String description, Map<String, Object> params, Boolean needsApproval);

    /** A set row with its members set: which tools are in, and which ask first. */
    UserTool add(UserId userId, AgentId agentId, String toolName, String alias,
                        String description, Map<String, Object> params, Boolean needsApproval,
                        Map<String, UserTool.Member> members);

    /** Changes one of {@code userId}'s own; empty when the id is not theirs. */
    Optional<UserTool> update(UserId userId, UserToolId id, String alias, String description,
                                     Map<String, Object> params, Boolean enabled, Boolean needsApproval);

    /** Sets a set row's members anew; empty when the id is not theirs. */
    Optional<UserTool> updateMembers(UserId userId, UserToolId id, Map<String, UserTool.Member> members);

    /** Takes it out of the user's account; false when the id is not theirs. */
    boolean remove(UserId userId, UserToolId id);

    /** Switches one of the user's own on or off without touching anything else. */
    Optional<UserTool> setEnabled(UserId userId, UserToolId id, boolean enabled);
}
