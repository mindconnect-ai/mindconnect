package ai.mindconnect.agent.admin.setup;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.service.ToolBundles;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import ai.mindconnect.agent.tool.service.UserToolPolicy;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.user.domain.UserTool;
import ai.mindconnect.user.domain.UserToolId;
import ai.mindconnect.user.port.in.UserToolService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * What a user keeps in their own tool account, and what they could add — the
 * catalogue and the store in one place, so neither the page nor the controller
 * has to know about both.
 *
 * <p>Every part is optional: without a {@link ToolRegistry} there is nothing to
 * offer, without a {@link UserToolService} nothing to store. Then the tab says
 * so rather than failing.
 */
@Service
public class UserTools {

    private final ObjectProvider<ToolRegistry> tools;
    private final ObjectProvider<UserToolService> userTools;
    private final ToolConnections connections;
    /** Which tools users may add: the namespace's tool settings, else the read-only default. */
    private final UserToolPolicy policy;

    public UserTools(ObjectProvider<ToolRegistry> tools, ObjectProvider<UserToolService> userTools,
                     ToolConnections connections, ObjectProvider<ToolRepository> toolSettings) {
        this.tools = Objects.requireNonNull(tools, "tools");
        this.userTools = Objects.requireNonNull(userTools, "userTools");
        this.connections = Objects.requireNonNull(connections, "connections");
        this.policy = UserToolPolicy.of(() -> Optional.ofNullable(toolSettings.getIfAvailable()));
    }

    /** True when this host can keep a user's own tools at all. */
    public boolean available() {
        return userTools.getIfAvailable() != null;
    }

    public Optional<UserToolService> service() {
        return Optional.ofNullable(userTools.getIfAvailable());
    }

    /** What {@code user} keeps, by the name it appears under. */
    public List<UserTool> of(UserId user) {
        return service().map(service -> service.getUserTools(user)).orElse(List.of());
    }

    public Optional<UserTool> find(UserId user, UserToolId id) {
        return service().flatMap(service -> service.findUserTool(user, id));
    }

    /**
     * What a user could add, grouped as the catalogue groups it: the tools the
     * namespace's admins let users add ({@link UserToolPolicy}). The inline
     * delegation tools are left out: they have no registry implementation, and
     * offering them would produce a tool that never resolves.
     */
    public Map<String, Set<String>> catalogue() {
        ToolRegistry registry = tools.getIfAvailable();
        if (registry == null) {
            return Map.of();
        }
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

    /** The same catalogue as things to pick whole: groups, subgroups, connections, single tools. */
    public ToolBundles bundles() {
        ToolRegistry registry = tools.getIfAvailable();
        Set<String> known = new java.util.HashSet<>();
        catalogue().values().forEach(known::addAll);
        return registry == null ? ToolBundles.none() : ToolBundles.of(registry, known::contains);
    }

    /** True when the catalogue knows this name or set — a hand-typed URL must not store nonsense. */
    public boolean isKnown(String toolName) {
        if (ToolBundles.isSet(toolName)) return bundles().find(toolName).isPresent();
        return catalogue().values().stream().anyMatch(names -> names.contains(toolName));
    }

    /** The tools behind a name: the set's members, or the name itself. */
    public List<String> membersOf(String toolName) {
        return ToolBundles.isSet(toolName) ? bundles().expand(List.of(toolName)) : List.of(toolName);
    }

    /** The account a tool runs on, if it runs on one. */
    public Optional<ConnectionSpec> connectionSpecOf(String toolName) {
        ToolRegistry registry = tools.getIfAvailable();
        if (registry == null) return Optional.empty();
        if (!ToolBundles.isSet(toolName)) return registry.connectionSpecOf(toolName);
        // A set runs on one kind of account only when every member does.
        Optional<ConnectionSpec> shared = Optional.empty();
        for (String member : membersOf(toolName)) {
            Optional<ConnectionSpec> spec = registry.connectionSpecOf(member);
            if (spec.isEmpty()) return Optional.empty();
            if (shared.isEmpty()) shared = spec;
            else if (!shared.get().provider().equals(spec.get().provider())) return Optional.empty();
        }
        return shared;
    }

    /** The connections {@code user} could point this tool at; empty when it needs none. */
    public List<Connection> connectionsFor(UserId user, String toolName) {
        return connectionSpecOf(toolName)
                .map(spec -> connections.of(user, spec.provider()))
                .orElse(List.of());
    }
}
