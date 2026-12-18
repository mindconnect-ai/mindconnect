package ai.mindconnect.agent.tool.port.out;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.schema.Schema;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Turns an agent's tool bindings into runnable {@link Tool}s for one call, as a {@link ToolProvider} does
 * for its own tools: asked with a {@link ToolRequest}, named like the provider.
 */
public interface ToolRegistry {

    /** The tool the request asks for; empty when no source makes it, or not for this caller. */
    Optional<Tool> resolve(ToolRequest request);

    /** Every name the registry resolves; empty for registries that don't enumerate. */
    default Set<String> toolNames() { return Set.of(); }

    /**
     * Every resolvable tool name by its group, groups and names sorted; like
     * {@link #toolNames()} the view reflects the registry's current state.
     */
    default Map<String, Set<String>> toolNamesByGroup() {
        Set<String> names = toolNames();
        return names.isEmpty() ? Map.of() : Map.of(ToolProvider.DEFAULT_GROUP, names);
    }

    /** The overrides schema the tool declares ({@link ToolProvider#overridesSchema}); empty when none. */
    default Optional<Schema> overridesSchema(String toolName) { return Optional.empty(); }

    /** The finer rubric inside the tool's group; empty when it comes from a single source. */
    default Optional<String> subgroup(String toolName) { return Optional.empty(); }

    /**
     * Every account the tool sources want a user to connect, one per provider:
     * two sources naming the same provider mean the same connection, and the
     * first declaration wins.
     */
    default List<ConnectionSpec> connectionSpecs() { return List.of(); }

    /** The account one tool runs on, so a screen can ask which one before the tool is ever called. */
    default Optional<ConnectionSpec> connectionSpec(String toolName) { return Optional.empty(); }

    /**
     * The providers whose accounts one tool can run on: the provider of its
     * {@link #connectionSpec spec}, or, for a tool that works on every kind
     * of account (the mail tools), the providers of those accounts. Empty for
     * a tool that needs no account.
     */
    default Set<String> connectionProviders(String toolName) {
        return connectionSpec(toolName).map(spec -> Set.of(spec.provider())).orElse(Set.of());
    }

    /** The first tester a source declaring {@code provider} offers. */
    default Optional<ConnectionTester> connectionTester(String provider) { return Optional.empty(); }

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
