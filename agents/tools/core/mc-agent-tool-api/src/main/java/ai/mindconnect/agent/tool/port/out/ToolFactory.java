package ai.mindconnect.agent.tool.port.out;

import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolVariable;

import java.util.Optional;

/**
 * SPI for contributing a single built-in tool to the agent runtime.
 *
 * <p>Each factory is responsible for one tool name. Implementations are
 * discovered via {@link java.util.ServiceLoader}. Each tool module ships a
 * file:
 * <pre>
 *   META-INF/services/ai.mindconnect.agent.tool.port.out.ToolFactory
 * </pre>
 * containing the fully-qualified class names of every factory it provides
 * (one per line).
 *
 * <p>Lifecycle:
 * <ol>
 *   <li>The runtime instantiates each factory via its public no-arg constructor.</li>
 *   <li>{@link #bind(ToolEnvironment)} is called exactly once with the runtime
 *       environment so the factory can capture only the dependencies it needs.</li>
 *   <li>{@link #isAvailable()} is consulted to decide whether the factory can
 *       serve requests at all (e.g. a missing API key may disable a tool).</li>
 *   <li>{@link #create(ToolBinding, Optional)} is invoked per tool resolution.</li>
 * </ol>
 */
public interface ToolFactory {

    /** The factory of a tool a program made itself: every binding of its name gets that tool. */
    static ToolFactory of(Tool tool) {
        return new ToolFactory() {
            @Override
            public String name() {
                return tool.definition().name();
            }

            @Override
            public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
                return tool;
            }
        };
    }

    /** Unique tool name this factory produces (e.g. {@code "web_search"}). */
    String name();

    /**
     * Rubric under which this tool is shown in catalogs and pickers
     * (e.g. {@code "web"}, {@code "documents"}, {@code "files"}).
     * Lowercase; UIs capitalize for display. Most built-in names already
     * follow the {@code group_name} convention (e.g. {@code web_search}).
     * Default {@code "general"}.
     */
    default String group() { return "general"; }

    /**
     * Called once after construction to wire the factory against the runtime
     * environment. Default implementation does nothing; override to grab
     * services or configuration from {@code env}.
     */
    default void bind(ToolEnvironment env) {}

    /**
     * Whether this factory has everything it needs to produce a working tool.
     * Defaults to {@code true}; override to disable the factory when required
     * configuration is missing.
     */
    default boolean isAvailable() { return true; }

    /**
     * What an unavailable factory lacks, said to whoever names its tool — such as the setting to set.
     * A factory that is unavailable for nobody's fault but its own may keep the default.
     */
    default String unavailableBecause() { return "the tool reports itself unavailable"; }

    /**
     * JSON-Schema-shaped description of the config overrides this tool
     * understands in {@link ToolBinding#overrides()}
     * — operator-level settings the LLM never sees (e.g. {@code baseDir} for
     * file-rooted tools, {@code network} for code execution). Admin UIs render
     * this so overrides are discoverable instead of doc-only knowledge. The
     * keys the framework reads itself ({@link ToolBinding#forTool},
     * {@link ToolBinding#withFixedParameter}, {@link ToolBinding#withRequiredParameter})
     * are not listed here. Default: no overrides.
     */
    default java.util.Map<String, Object> overridesSchema() { return java.util.Map.of(); }

    /**
     * The user variables this tool needs somebody to fill in — declared, not
     * read: the value still arrives through the {@code EnvVarResolver} chain
     * at call time. The installation lists them on a user's profile, writes
     * the ones with a default, and says so on the next sign-in when a
     * required one is nowhere to be found. Default: none, which is right for
     * every tool an operator configures once for everybody.
     *
     * <p>Declared here rather than beside {@link #isAvailable()} on purpose:
     * a tool whose variables are personal is <em>available</em> — it is this
     * user who is not set up yet, and the answer differs per user, while
     * availability is decided once at bind time.
     */
    default java.util.List<ToolVariable> userVariables() { return java.util.List.of(); }

    /**
     * The account this tool runs on, when it runs on one — a mailbox, a
     * calendar. Declared like {@link #userVariables()} and for the same
     * reason: this says <em>that</em> one is needed and how a user comes by
     * it; <em>whose</em> is answered per call, from the connections of
     * whoever the call runs for.
     *
     * <p>A tool that declares one should implement {@link ConnectedTool}:
     * the registry then hands it the resolved account and answers a call
     * that has none without entering the tool. Default: no account needed.
     */
    default Optional<ConnectionSpec> connectionSpec() { return Optional.empty(); }

    /**
     * A way to try a connection of {@link #connectionSpec()} out from the
     * Connections page, without a tool call. Empty means the page offers no
     * test button for this provider. Default: empty.
     */
    default java.util.Optional<ConnectionTester> connectionTester() { return java.util.Optional.empty(); }

    /**
     * Builds the tool for one binding, for whoever it works for. The binding
     * is the agent's entry for this tool: its name, and what the agent set for
     * it, read with {@link ToolBinding#overrides()},
     * {@link ToolBinding#description()} and the binding's other readers. {@code caller}
     * is empty where nobody calls in particular — a bare loop, a catalog
     * looking at the tool — and a tool that needs no user works the same
     * either way; one that works below a session's directory falls back to
     * its configured base directory.
     */
    Tool create(ToolBinding binding, Optional<ToolCallScope> caller);
}
