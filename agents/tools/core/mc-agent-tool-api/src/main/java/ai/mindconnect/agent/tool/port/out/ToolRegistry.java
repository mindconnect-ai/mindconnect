package ai.mindconnect.agent.tool.port.out;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolVariable;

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

    Optional<Tool> resolve(AgentTool agentTool, Optional<ToolCallScope> caller);

    default List<Tool> resolveAll(List<AgentTool> agentTools, Optional<ToolCallScope> caller) {
        return agentTools.stream()
                .filter(AgentTool::enabled)
                .map(t -> resolve(t, caller))
                .filter(Optional::isPresent)
                .map(Optional::get)
                .toList();
    }

    /**
     * Names of all tools known to this registry. Used by admin UIs to render
     * a selection dropdown when configuring an agent's tool list. Order is
     * deterministic (typically registration order). Default: empty for
     * registries that don't enumerate.
     */
    default Set<String> knownToolNames() { return Set.of(); }

    /**
     * Every resolvable tool name, grouped by its rubric ({@code ToolFactory.group()} /
     * {@code MultiToolProvider.group()}) — for catalogs and pickers that present
     * tools by category (agent functions, web tools, document tools, …). Groups
     * and names are sorted; like {@link #knownToolNames()} the view reflects the
     * registry's <em>current</em> state. Default: everything under "General".
     */
    default Map<String, Set<String>> toolNamesByGroup() {
        Set<String> names = knownToolNames();
        return names.isEmpty() ? Map.of() : Map.of("general", names);
    }

    /**
     * The config-overrides schema a tool declares ({@code ToolFactory.overridesSchema()}),
     * so admin UIs can show which override keys a tool supports. Empty for
     * tools that declare none (e.g. MCP tools, whose knobs are all parameters).
     */
    default Map<String, Object> overridesSchema(String toolName) { return Map.of(); }

    /**
     * The finer rubric a tool belongs to inside its group
     * ({@code MultiToolProvider.subgroup}), or null when it has none —
     * which is the case for every tool that comes from a single source.
     * Catalogs use it to break a large group into readable sections.
     */
    default String subgroupOf(String toolName) { return null; }

    /**
     * Every user variable the tool sources behind this registry declare
     * ({@code ToolFactory.userVariables()} / {@code MultiToolProvider.userVariables()}),
     * each stamped with the source that declared it. Names are unique: two
     * sources asking for {@code MC_EMAIL_HOST} mean the same variable, and the
     * first declaration wins. Default: empty, for registries that enumerate
     * nothing.
     */
    default List<ToolVariable> declaredVariables() { return List.of(); }

    /**
     * Every account the tool sources behind this registry want a user to
     * connect ({@code connectionSpec()}), one per provider: two sources that
     * name {@code "microsoft"} mean the same connection, and the first
     * declaration wins. What the Verbindungen page renders, and what the
     * sign-in check reads. Default: empty.
     */
    default List<ConnectionSpec> connectionSpecs() { return List.of(); }

    /**
     * The account one tool runs on, if it runs on one — the spec of the source
     * that serves this name. What a screen needs to ask "which of your
     * mailboxes should this one use?" before the tool has ever been called.
     * Default: empty.
     */
    default Optional<ConnectionSpec> connectionSpecOf(String toolName) { return Optional.empty(); }

    /**
     * How to try a connection of {@code provider} out, if any source that
     * declares that provider offers one — the first that does wins, like the
     * spec. Default: empty.
     */
    default Optional<ConnectionTester> connectionTesterOf(String provider) { return Optional.empty(); }

    /**
     * Lets go of whatever the tools hold for one session — a pooled connection,
     * a started container. Called by whoever ends the session: deleting a
     * session (a {@code SessionCleanup} of the tool registry plugin), and the
     * tool test bench, whose sessions last one call. Idempotent, and safe
     * for a session that never used a tool. Default: nothing is held.
     */
    default void releaseSession(SessionId sessionId) { }

    /**
     * The registry this one decorates, or itself when it decorates nothing.
     * What belongs to the registry at the bottom — the warm-up of
     * {@code SpiToolRegistry} — is reached by following this down.
     */
    default ToolRegistry source() { return this; }
}
