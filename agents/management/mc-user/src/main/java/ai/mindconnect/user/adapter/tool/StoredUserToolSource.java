package ai.mindconnect.user.adapter.tool;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.service.ToolBundles;
import ai.mindconnect.agent.tool.service.UserToolPolicy;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.loop.tool.AliasTool;
import ai.mindconnect.agent.loop.tool.PinnedParamsTool;
import ai.mindconnect.agent.tool.port.out.UserToolSource;
import ai.mindconnect.common.TestOnly;
import ai.mindconnect.user.domain.UserTool;
import ai.mindconnect.user.port.in.UserToolService;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Lays what a user keeps in their own account over what the agent lists.
 *
 * <p>Nothing new is invented here: a user binding becomes an ordinary
 * {@link ToolBinding} with the overrides the runtime already understands
 * ({@link AliasTool}, {@link PinnedParamsTool}).
 *
 * <p>The agent's list comes first, so the tools an agent was built around stay
 * in front of the ones a person brought along.
 */
public class StoredUserToolSource implements UserToolSource {

    private final UserToolService userToolService;
    private final Supplier<ToolRegistry> registry;
    private final UserToolPolicy policy;

    /**
     * @param registry where a set row ({@code group:email}) is expanded into
     *                 its tools — looked up per call, because the registry
     *                 may come to life after this source does. Null means set
     *                 rows are left out rather than guessed at.
     * @param policy   which tools a user may add to an agent that does not list
     *                 them; one stored before the namespace's admins took it
     *                 away stays out of the chats until they allow it again
     */
    public StoredUserToolSource(UserToolService userToolService, Supplier<ToolRegistry> registry,
                                UserToolPolicy policy) {
        this.userToolService = Objects.requireNonNull(userToolService, "userToolService");
        this.registry = registry == null ? () -> null : registry;
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    /** Every tool may be added, as before the namespace said which. */
    @TestOnly
    public StoredUserToolSource(UserToolService userToolService) {
        this(userToolService, null, toolName -> true);
    }

    @Override
    public List<ToolBinding> apply(UserId userId, AgentId agentId, List<ToolBinding> agentRefs) {
        if (userId == null) {
            return agentRefs;                       // work on nobody's behalf keeps the agent's list
        }
        List<UserTool> mine = userToolService.getUserTools(userId, agentId);
        if (mine.isEmpty()) {
            return agentRefs;
        }
        Map<String, ToolBinding> byName = new LinkedHashMap<>();
        for (ToolBinding ref : agentRefs) {
            byName.put(ref.name(), ref);
        }
        ToolBundles bundles = null;
        for (UserTool tool : mine) {
            if (ToolBundles.isSet(tool.toolName())) {
                // One row for the set — the account, the switch and the
                // approval hold for every tool in it, and a tool the group
                // gains later is in from the next chat on.
                if (bundles == null) bundles = bundlesOrNull();
                if (bundles == null) continue;
                for (String member : bundles.expand(List.of(tool.toolName()))) {
                    UserTool asMember = tool.member(member);
                    if (!asMember.offered()) {
                        byName.remove(member);       // the row is off, or this one tool was taken out
                        continue;
                    }
                    if (!byName.containsKey(member) && !policy.allows(member)) continue;
                    byName.put(member, merge(byName.get(member), asMember));
                }
                continue;
            }
            String name = tool.effectiveName();
            if (!tool.offered()) {
                byName.remove(name);                // they do not want it in their chats
                continue;
            }
            // Laid over a tool the agent lists, a user binding only renames, pins or tightens it;
            // adding one is what the namespace's admins decide.
            if (!byName.containsKey(name) && !policy.allows(tool.toolName())) continue;
            byName.put(name, merge(byName.get(name), tool));
        }
        return List.copyOf(byName.values());
    }

    private ToolBundles bundlesOrNull() {
        ToolRegistry found = registry.get();
        return found == null ? null : ToolBundles.of(found, name -> true);
    }

    /**
     * One user binding as an agent binding. {@code base} is what the agent
     * already said about this name, or null when the user is adding a tool the
     * agent does not list.
     *
     * <p>What the agent said about its own binding holds: its pinned values,
     * its approval, and which tool the name stands for. A user binding that
     * would put a different tool under a name the agent already uses is
     * therefore left out, and the agent's entry stays as it was — the user can
     * still add that tool under a name of its own.
     */
    private static ToolBinding merge(ToolBinding base, UserTool mine) {
        if (base != null && !base.toolName().equals(mine.toolName())) {
            return base;
        }
        Map<String, Object> overrides = new LinkedHashMap<>(base == null ? Map.of() : base.overrides());
        if (!mine.effectiveName().equals(mine.toolName())) {
            // Under a name of its own it has to say which tool it really is.
            overrides.put(AliasTool.OVERRIDE_KEY, mine.toolName());
        }
        if (!mine.params().isEmpty()) {
            overrides.put(PinnedParamsTool.OVERRIDE_KEY, pinned(base, mine));
        }
        boolean deferred = base != null && base.deferred();
        String description = mine.description() != null ? mine.description()
                : base == null ? null : base.description().orElse(null);
        return new ToolBinding(mine.effectiveName(), deferred, base == null ? Map.of() : base.metadata())
                // Stable across calls, and unique: the user binding's own id.
                .withMetadata(ToolBindingId.METADATA_KEY, mine.id().value())
                .withOverrides(overrides)
                .withDescription(description)
                // Tightened by either side, relaxed by neither.
                .withNeedsApproval((base != null && base.needsApproval()) || mine.tightensApproval());
    }

    /**
     * The user's values with the agent's pins over them — the agent wins on the
     * same key. A pin is how an agent is kept to one folder, one site, one
     * account; a person using the agent fills in what it left open, and does
     * not undo what it fixed.
     */
    private static Map<String, Object> pinned(ToolBinding base, UserTool mine) {
        Map<String, Object> merged = new LinkedHashMap<>(mine.params());
        if (base != null) {
            merged.putAll(base.fixedParameters());
        }
        return merged;
    }
}
