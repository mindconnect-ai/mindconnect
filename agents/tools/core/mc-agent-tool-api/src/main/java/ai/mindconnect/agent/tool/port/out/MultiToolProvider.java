package ai.mindconnect.agent.tool.port.out;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolVariable;

import java.util.Optional;
import java.util.Set;

/**
 * SPI for tool sources that contribute <em>multiple</em> tool names from a
 * single registration — complement to {@link ToolFactory} (which is strictly
 * 1:1 with a name).
 *
 * <p>Use cases:
 * <ul>
 *   <li>An MCP-server adapter that exposes a fixed bundle of sub-tools
 *       (e.g. {@code gmail_search_messages}, {@code gmail_read_message},
 *       {@code gmail_send_message}) sharing one underlying connection.</li>
 *   <li>Built-in tool bundles where several related tools share resources
 *       and want one place to manage them.</li>
 *   <li>Dynamic sources whose tool set changes at runtime — e.g. persisted
 *       workflows, where every workflow in the store is one tool.</li>
 * </ul>
 *
 * <p>Discovery: standard {@link java.util.ServiceLoader}, with
 * {@code META-INF/services/ai.mindconnect.agent.tool.port.out.MultiToolProvider}
 * listing one FQN per line, exactly like {@link ToolFactory}.
 *
 * <p>Lifecycle is symmetric to {@link ToolFactory}:
 * <ol>
 *   <li>The runtime instantiates the provider via its public no-arg constructor.</li>
 *   <li>{@link #bind(ToolEnvironment)} is invoked once; the provider captures
 *       only the dependencies it needs.</li>
 *   <li>{@link #isAvailable()} decides whether the provider participates at all
 *       (e.g. credentials missing → the whole bundle disappears).</li>
 *   <li>For each agent-configured tool the runtime calls
 *       {@link #create(String, ToolBinding, Optional)} to build a fresh
 *       {@link Tool} instance.</li>
 * </ol>
 */
public interface MultiToolProvider {

    /**
     * Tool names this provider serves <em>right now</em>. The registry
     * consults this on every lookup ({@link ToolRegistry#knownToolNames()}
     * aggregation, the admin UI dropdown, and name→provider resolution), so
     * the returned set may change over the provider's lifetime — a provider
     * backed by mutable data should re-read its source here rather than
     * caching at {@link #bind}. Keep it cheap (an in-memory map or a
     * directory listing, not a network round-trip per call) and its order
     * stable.
     */
    Set<String> toolNames();

    /**
     * The provider's group — both the rubric under which its tools appear in
     * catalogs/pickers and the <em>machine namespace</em> its tool names live
     * in: by convention a provider's tool names compose as
     * {@code group() + "_" + localName} (group {@code "workflow"}, workflow
     * {@code "pipeline"} → tool {@code "workflow_pipeline"}; group
     * {@code "gmail"} → {@code "gmail_search_messages"}). Lowercase; UIs
     * capitalize for display. Default {@code "general"}.
     */
    default String group() { return "general"; }

    /**
     * Optional finer rubric <em>within</em> {@link #group()}, for a provider
     * that speaks for several sources at once: the MCP provider serves every
     * registered server, and its tools want to be read per server rather than
     * as one heap of forty. Returns the source's name — a server id, a
     * store, whatever the provider groups by — or {@code null} for tools
     * that have no such source, which is the default and what every existing
     * provider does.
     *
     * <p>Presentation only. Tool names stay unique across the whole
     * registry, so nothing resolves differently because of a subgroup.
     */
    default String subgroup(String toolName) { return null; }

    /** Optional capture of runtime dependencies; default is a no-op. */
    default void bind(ToolEnvironment env) {}

    /**
     * False disables the entire bundle — neither {@link #toolNames()} nor
     * {@link #create} will be honored by the registry. Default {@code true}.
     */
    default boolean isAvailable() { return true; }

    /**
     * Lets go of whatever this provider holds for one session — the MCP
     * provider's pooled connections and the containers behind them. The
     * registry forwards {@link ToolRegistry#releaseSession} here. Idempotent;
     * the default is a no-op for providers that hold nothing per session.
     */
    default void releaseSession(SessionId sessionId) {}

    /**
     * The user variables this provider's tools need somebody to fill in; see
     * {@link ToolFactory#userVariables()}. The whole bundle declares them
     * together, because one connection is what they share — a mail provider's
     * host, account and password are one set of credentials, not one per tool.
     */
    default java.util.List<ToolVariable> userVariables() { return java.util.List.of(); }

    /**
     * The account this provider's tools run on; see
     * {@link ToolFactory#connectionSpec()}. Declared once for the bundle,
     * because one set of credentials is what its tools share.
     */
    default Optional<ConnectionSpec> connectionSpec() { return Optional.empty(); }

    /**
     * A way to try a connection of {@link #connectionSpec()} out from the
     * Connections page, without a tool call. Empty means the page offers no
     * test button for this provider. Default: empty.
     */
    default Optional<ConnectionTester> connectionTester() { return Optional.empty(); }

    /**
     * Build a tool for the given name. Returns {@link Optional#empty()} if
     * the name is not served by this provider; the registry then continues
     * with the next provider. {@code caller} is empty where nobody calls in
     * particular; see {@link ToolFactory#create(ToolBinding, Optional)}.
     */
    Optional<Tool> create(String toolName, ToolBinding binding, Optional<ToolCallScope> caller);
}
