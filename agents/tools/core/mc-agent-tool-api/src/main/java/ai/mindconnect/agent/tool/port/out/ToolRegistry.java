package ai.mindconnect.agent.tool.port.out;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Turns an agent's tool bindings into runnable {@link Tool}s for one call.
 *
 * <p>Every resolution takes the {@link ToolCallScope} of that call — user,
 * session, agent — as one value, or none where nobody calls in particular.
 */
public interface ToolRegistry {

    Optional<Tool> resolve(ToolBinding binding, Optional<ToolCallScope> caller);

    default List<Tool> resolveAll(List<ToolBinding> bindings, Optional<ToolCallScope> caller) {
        return bindings.stream()
                .map(t -> resolve(t, caller))
                .filter(Optional::isPresent)
                .map(Optional::get)
                .toList();
    }

    /** Empty for registries that don't enumerate. */
    default Set<String> knownToolNames() { return Set.of(); }

    /**
     * Every resolvable tool name by its group, groups and names sorted; like
     * {@link #knownToolNames()} the view reflects the registry's current state.
     */
    default Map<String, Set<String>> toolNamesByGroup() {
        Set<String> names = knownToolNames();
        return names.isEmpty() ? Map.of() : Map.of(ToolProvider.DEFAULT_GROUP, names);
    }

    /** The overrides schema the tool declares ({@code ToolProvider.overridesSchema()}); empty when none. */
    default Map<String, Object> overridesSchema(String toolName) { return Map.of(); }

    /** The finer rubric inside the tool's group, or null when it comes from a single source. */
    default String subgroupOf(String toolName) { return null; }

    /**
     * Every account the tool sources want a user to connect, one per provider:
     * two sources naming the same provider mean the same connection, and the
     * first declaration wins.
     */
    default List<ConnectionSpec> connectionSpecs() { return List.of(); }

    /** The account one tool runs on, so a screen can ask which one before the tool is ever called. */
    default Optional<ConnectionSpec> connectionSpecOf(String toolName) { return Optional.empty(); }

    /**
     * The providers whose accounts one tool can run on: the provider of its
     * {@link #connectionSpecOf spec}, or, for a tool that works on every kind
     * of account (the mail tools), the providers of those accounts. Empty for
     * a tool that needs no account.
     */
    default Set<String> connectionProvidersOf(String toolName) {
        return connectionSpecOf(toolName).map(spec -> Set.of(spec.provider())).orElse(Set.of());
    }

    /** The first tester a source declaring {@code provider} offers. */
    default Optional<ConnectionTester> connectionTesterOf(String provider) { return Optional.empty(); }

    /**
     * Lets go of whatever the tools hold for one session, such as a pooled
     * connection or a started container. Idempotent, and safe for a session
     * that never used a tool.
     */
    default void releaseSession(SessionId sessionId) { }

    /**
     * Why a tool of this name is on the class path but cannot be made, such as a key nobody set; empty
     * for a tool that can be made and for a name the registry does not know.
     */
    default Optional<String> unavailableBecause(String toolName) { return Optional.empty(); }

    /** The registry this one decorates, or itself when it decorates nothing. */
    default ToolRegistry source() { return this; }

    /** The registry beneath every layer: it still knows the tools each layer above takes away. */
    default ToolRegistry root() {
        ToolRegistry root = this;
        while (root.source() != root) {
            root = root.source();
        }
        return root;
    }
}
