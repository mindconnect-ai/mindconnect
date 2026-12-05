package ai.mindconnect.agent.tool.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ConnectionTester;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;

/**
 * Base for a {@link ToolRegistry} that decorates another: everything is forwarded, less the tools
 * {@link #hidden()} names, which never resolve and leave the catalogs. {@link #source()} is the
 * registry decorated.
 */
public abstract class ForwardingToolRegistry implements ToolRegistry {

    protected final ToolRegistry delegate;

    protected ForwardingToolRegistry(ToolRegistry delegate) {
        this.delegate = delegate;
    }

    /** The tools left out, by the name the registry knows; asked once per call. Hides nothing by default. */
    protected Predicate<String> hidden() {
        return name -> false;
    }

    /** By the name the registry knows, so an agent's alias does not bring a hidden tool back. */
    @Override
    public Optional<Tool> resolve(ToolBinding binding, Optional<ToolCallScope> caller) {
        return hidden().test(binding.toolName()) ? Optional.empty() : delegate.resolve(binding, caller);
    }

    @Override
    public Set<String> knownToolNames() {
        Predicate<String> hidden = hidden();
        Set<String> kept = new LinkedHashSet<>(delegate.knownToolNames());
        kept.removeIf(hidden);
        return kept;
    }

    @Override
    public Map<String, Set<String>> toolNamesByGroup() {
        Predicate<String> hidden = hidden();
        Map<String, Set<String>> byGroup = new TreeMap<>();
        delegate.toolNamesByGroup().forEach((group, names) -> {
            Set<String> kept = new TreeSet<>(names);
            kept.removeIf(hidden);
            if (!kept.isEmpty()) {
                byGroup.put(group, kept);
            }
        });
        return byGroup;
    }

    @Override
    public Map<String, Object> overridesSchema(String toolName) {
        return delegate.overridesSchema(toolName);
    }

    @Override
    public String subgroupOf(String toolName) {
        return delegate.subgroupOf(toolName);
    }

    @Override
    public List<ConnectionSpec> connectionSpecs() {
        return delegate.connectionSpecs();
    }

    @Override
    public Optional<ConnectionSpec> connectionSpecOf(String toolName) {
        return delegate.connectionSpecOf(toolName);
    }

    @Override
    public Set<String> connectionProvidersOf(String toolName) {
        return delegate.connectionProvidersOf(toolName);
    }

    @Override
    public Optional<ConnectionTester> connectionTesterOf(String provider) {
        return delegate.connectionTesterOf(provider);
    }

    @Override
    public Optional<String> unavailableBecause(String toolName) {
        return delegate.unavailableBecause(toolName);
    }

    /** A hidden tool holds nothing, the rest is held beneath, which has to hear about the session. */
    @Override
    public void releaseSession(SessionId sessionId) {
        delegate.releaseSession(sessionId);
    }

    @Override
    public ToolRegistry source() {
        return delegate;
    }
}
