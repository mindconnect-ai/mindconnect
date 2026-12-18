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
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ConnectionTester;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.schema.Schema;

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
    public Optional<Tool> resolve(ToolRequest request) {
        return hidden().test(request.toolName()) ? Optional.empty() : delegate.resolve(request);
    }

    @Override
    public Set<String> toolNames() {
        Predicate<String> hidden = hidden();
        Set<String> kept = new LinkedHashSet<>(delegate.toolNames());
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
    public Optional<Schema> overridesSchema(String toolName) {
        return delegate.overridesSchema(toolName);
    }

    @Override
    public Optional<String> subgroup(String toolName) {
        return delegate.subgroup(toolName);
    }

    @Override
    public List<ConnectionSpec> connectionSpecs() {
        return delegate.connectionSpecs();
    }

    @Override
    public Optional<ConnectionSpec> connectionSpec(String toolName) {
        return delegate.connectionSpec(toolName);
    }

    @Override
    public Set<String> connectionProviders(String toolName) {
        return delegate.connectionProviders(toolName);
    }

    @Override
    public Optional<ConnectionTester> connectionTester(String provider) {
        return delegate.connectionTester(provider);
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
