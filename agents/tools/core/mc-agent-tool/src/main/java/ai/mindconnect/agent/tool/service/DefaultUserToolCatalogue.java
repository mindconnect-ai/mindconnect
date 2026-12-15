package ai.mindconnect.agent.tool.service;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;

/** The {@link UserToolCatalogue} over the tool registry, asked at each call, and the policy of the namespace. */
public final class DefaultUserToolCatalogue implements UserToolCatalogue {

    /** Tools that run other agents: what a user brings along never starts another agent. */
    private static final Set<String> NEVER_OFFERED = Set.of("run_agent", "run_agents");

    private final Supplier<Optional<ToolRegistry>> toolRegistry;
    private final UserToolPolicy policy;

    public DefaultUserToolCatalogue(Supplier<Optional<ToolRegistry>> toolRegistry, UserToolPolicy policy) {
        this.toolRegistry = Objects.requireNonNull(toolRegistry, "toolRegistry");
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    @Override
    public Map<String, Set<String>> getTools() {
        ToolRegistry registry = toolRegistry.get().orElse(null);
        if (registry == null) {
            return Map.of();
        }
        Map<String, Set<String>> byGroup = new LinkedHashMap<>();
        registry.toolNamesByGroup().forEach((group, names) -> {
            Set<String> offered = new LinkedHashSet<>(names);
            offered.removeIf(name -> !policy.allows(name) || NEVER_OFFERED.contains(name));
            if (!offered.isEmpty()) byGroup.put(group, offered);
        });
        return byGroup;
    }

    @Override
    public ToolBundles getBundles() {
        ToolRegistry registry = toolRegistry.get().orElse(null);
        if (registry == null) {
            return ToolBundles.none();
        }
        Set<String> offered = new HashSet<>();
        getTools().values().forEach(offered::addAll);
        return ToolBundles.of(registry, offered::contains);
    }

    @Override
    public boolean contains(String toolName) {
        if (ToolBundles.isSet(toolName)) return getBundles().find(toolName).isPresent();
        return getTools().values().stream().anyMatch(names -> names.contains(toolName));
    }

    @Override
    public List<String> getMembers(String toolName) {
        return ToolBundles.isSet(toolName) ? getBundles().expand(List.of(toolName)) : List.of(toolName);
    }

    @Override
    public Optional<ConnectionSpec> findConnectionSpec(String toolName) {
        ToolRegistry registry = toolRegistry.get().orElse(null);
        if (registry == null) return Optional.empty();
        if (!ToolBundles.isSet(toolName)) return registry.connectionSpecOf(toolName);
        Optional<ConnectionSpec> shared = Optional.empty();
        for (String member : getMembers(toolName)) {
            Optional<ConnectionSpec> spec = registry.connectionSpecOf(member);
            if (spec.isEmpty()) return Optional.empty();
            if (shared.isEmpty()) shared = spec;
            else if (!shared.get().provider().equals(spec.get().provider())) return Optional.empty();
        }
        return shared;
    }
}
