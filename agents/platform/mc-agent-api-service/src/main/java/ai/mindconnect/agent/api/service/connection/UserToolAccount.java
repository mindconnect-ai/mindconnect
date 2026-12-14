package ai.mindconnect.agent.api.service.connection;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.service.ToolBundles;
import ai.mindconnect.agent.tool.service.UserToolPolicy;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.domain.UserTool;
import ai.mindconnect.user.domain.UserToolChange;
import ai.mindconnect.user.domain.UserToolId;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * What a user keeps in their own tool account, and what they could add — the
 * catalogue and the store in one place, so neither the page nor the controller
 * has to know about both.
 *
 * <p>Every part is optional: without a {@link ToolRegistry} there is nothing to
 * offer, without a {@link UserToolService} nothing to store. Then the tab says
 * so rather than failing.
 */
public class UserToolAccount {

    private final ManagementRuntime runtime;
    private final ToolConnectionService toolConnectionService;

    public UserToolAccount(ManagementRuntime runtime, ToolConnectionService toolConnectionService) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.toolConnectionService = Objects.requireNonNull(toolConnectionService, "toolConnectionService");
    }

    /** Whether the runtime keeps users' own tools at all. */
    public boolean keepsUserTools() {
        return userToolService().isPresent();
    }

    /** The tools {@code user} keeps in their account; empty without a store. */
    public List<UserTool> toolsOf(UserId user) {
        return userToolService().map(service -> service.getUserTools(user)).orElse(List.of());
    }

    /** The tool {@code id} of {@code user}, if it is theirs. */
    public Optional<UserTool> findTool(UserId user, UserToolId id) {
        return userToolService().flatMap(service -> service.findUserTool(user, id));
    }

    /**
     * Adds {@code tool} to the account of {@code user}.
     *
     * @throws IllegalArgumentException if the tool cannot be added as given
     * @throws IllegalStateException if the runtime keeps no user tools
     */
    public UserTool addTool(UserId user, NewUserTool tool) {
        return userToolServiceOrFail().create(user, tool);
    }

    /**
     * Changes the tool {@code id} of {@code user} as {@code change} says.
     *
     * @throws IllegalArgumentException if the change is not valid
     * @throws IllegalStateException if the runtime keeps no user tools
     */
    public Optional<UserTool> changeTool(UserId user, UserToolId id, UserToolChange change) {
        return userToolServiceOrFail().update(user, id, change);
    }

    /**
     * Replaces the members of the tool set {@code id} of {@code user}.
     *
     * @throws IllegalStateException if the runtime keeps no user tools
     */
    public Optional<UserTool> changeMembers(UserId user, UserToolId id, Map<String, UserTool.Member> members) {
        return userToolServiceOrFail().updateMembers(user, id, members);
    }

    /** Offers the tool {@code id} of {@code user} in their chats again; nothing without a store. */
    public void offerInChats(UserId user, UserToolId id) {
        userToolService().ifPresent(service -> service.setEnabled(user, id, true));
    }

    /** Keeps the tool {@code id} of {@code user} out of their chats; nothing without a store. */
    public void takeOutOfChats(UserId user, UserToolId id) {
        userToolService().ifPresent(service -> service.setEnabled(user, id, false));
    }

    /** Removes the tool {@code id} from the account of {@code user}; nothing without a store. */
    public void removeTool(UserId user, UserToolId id) {
        userToolService().ifPresent(service -> service.delete(user, id));
    }

    /** The tools a user may add, by group, as the namespace's tool settings allow. */
    public Map<String, Set<String>> catalogue() {
        ToolRegistry registry = toolRegistry().orElse(null);
        if (registry == null) {
            return Map.of();
        }
        UserToolPolicy policy = userToolPolicy();
        Map<String, Set<String>> byGroup = new LinkedHashMap<>();
        registry.toolNamesByGroup().forEach((group, names) -> {
            Set<String> offered = new java.util.LinkedHashSet<>(names);
            offered.removeIf(name -> !policy.allows(name));
            offered.remove("run_agent");
            offered.remove("run_agents");
            if (!offered.isEmpty()) byGroup.put(group, offered);
        });
        return byGroup;
    }

    /** The tools and tool sets a user may add, for the picker. */
    public ToolBundles bundles() {
        ToolRegistry registry = toolRegistry().orElse(null);
        Set<String> known = new java.util.HashSet<>();
        catalogue().values().forEach(known::addAll);
        return registry == null ? ToolBundles.none() : ToolBundles.of(registry, known::contains);
    }

    /** Whether {@code toolName} names a tool or tool set a user may add. */
    public boolean isKnown(String toolName) {
        if (ToolBundles.isSet(toolName)) return bundles().find(toolName).isPresent();
        return catalogue().values().stream().anyMatch(names -> names.contains(toolName));
    }

    /** The tools {@code toolName} stands for: the members of a set, else the tool itself. */
    public List<String> membersOf(String toolName) {
        return ToolBundles.isSet(toolName) ? bundles().expand(List.of(toolName)) : List.of(toolName);
    }

    /** What {@code toolName} needs connected; for a set, the one provider all members share. */
    public Optional<ConnectionSpec> connectionSpecOf(String toolName) {
        ToolRegistry registry = toolRegistry().orElse(null);
        if (registry == null) return Optional.empty();
        if (!ToolBundles.isSet(toolName)) return registry.connectionSpecOf(toolName);
        Optional<ConnectionSpec> shared = Optional.empty();
        for (String member : membersOf(toolName)) {
            Optional<ConnectionSpec> spec = registry.connectionSpecOf(member);
            if (spec.isEmpty()) return Optional.empty();
            if (shared.isEmpty()) shared = spec;
            else if (!shared.get().provider().equals(spec.get().provider())) return Optional.empty();
        }
        return shared;
    }

    /** The connections of {@code user} that {@code toolName} could run on. */
    public List<Connection> connectionsFor(UserId user, String toolName) {
        return connectionSpecOf(toolName)
                .map(spec -> toolConnectionService.connectionsOf(user, spec.provider()))
                .orElse(List.of());
    }

    private Optional<ToolRegistry> toolRegistry() {
        return runtime.find(ToolRegistry.class);
    }

    private Optional<UserToolService> userToolService() {
        return runtime.find(UserToolService.class);
    }

    private UserToolService userToolServiceOrFail() {
        return userToolService().orElseThrow(() -> new IllegalStateException("This host keeps no user tools"));
    }

    private UserToolPolicy userToolPolicy() {
        return runtime.find(UserToolPolicy.class).orElse(UserToolPolicy.DEFAULT::contains);
    }
}
