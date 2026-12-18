package ai.mindconnect.agent.tool.port.out;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.schema.Schema;

import java.util.Optional;
import java.util.Set;

/**
 * A source of one or more tools, discovered via {@link java.util.ServiceLoader}
 * ({@code META-INF/services/ai.mindconnect.agent.tool.port.out.ToolProvider}), bound once with the
 * {@link ToolEnvironment}, asked to build a tool per {@link ToolRequest}. Not the JDK's
 * {@code java.util.spi.ToolProvider}, which runs command-line tools.
 *
 * <p>Binding runs off the caller's thread and is tried again when it throws, so a provider that needs
 * something still starting comes up when that is there; one that binds and says it is unavailable is
 * skipped quietly and named, with {@link #unavailableBecause()}, to an agent that asks for its tool.
 */
public interface ToolProvider {

    /** The rubric of a tool that names none. */
    String DEFAULT_GROUP = "general";

    /** The provider of a tool a program made itself: every binding of its name gets that tool. */
    static ToolProvider of(Tool tool) {
        return new ToolProvider() {
            @Override
            public Set<String> toolNames() {
                return Set.of(tool.definition().name());
            }

            @Override
            public Optional<Tool> create(ToolRequest request) {
                return Optional.of(tool);
            }
        };
    }

    /**
     * The tool names this provider serves <em>right now</em>: asked on every lookup, so a provider backed
     * by mutable data re-reads its source here rather than caching at {@link #bind}. Keep it cheap and its
     * order stable; a provider whose names are fixed answers them before it is bound too.
     */
    Set<String> toolNames();

    /**
     * The rubric its tools appear under in catalogs and pickers and, for a provider of several, by
     * convention the prefix of their names ({@code group() + "_" + localName}). Lowercase.
     */
    default String group() { return DEFAULT_GROUP; }

    /**
     * A finer rubric within {@link #group()} for a provider that speaks for several sources at once, such
     * as one per MCP server; empty when the tool has no such source. Presentation only: tool names stay
     * unique across the registry.
     */
    default Optional<String> subgroup(String toolName) { return Optional.empty(); }

    /** Called once after construction, before any {@link #create}; tried again when it throws. */
    default void bind(ToolEnvironment env) {}

    /** False when what the tools need is missing, such as an API key: neither its names nor {@link #create} are honoured. */
    default boolean isAvailable() { return true; }

    /**
     * What an unavailable provider lacks, said to whoever names its tool — such as the setting to set.
     * A provider that is unavailable for nobody's fault but its own may keep the default.
     */
    default String unavailableBecause() { return "the tool reports itself unavailable"; }

    /**
     * The operator-level settings one tool understands in {@link ToolBinding#overrides()}, which the
     * model never sees, so they are discoverable; empty when it has none. The keys the framework reads
     * itself ({@link ToolBinding#forTool}, {@link ToolBinding#withFixedParameter},
     * {@link ToolBinding#withRequiredParameter}) are not listed.
     */
    default Optional<Schema> overridesSchema(String toolName) { return Optional.empty(); }

    /**
     * The account the tools run on, when they run on one: this says <em>that</em> one is needed;
     * <em>whose</em> is answered per call. Declared once for all of a provider's tools, because one set
     * of credentials is what they share. A tool that declares one should implement {@link ConnectedTool}.
     */
    default Optional<ConnectionSpec> connectionSpec() { return Optional.empty(); }

    /**
     * For a provider without a {@link #connectionSpec()} whose tools run on accounts other providers
     * declare — the mail tools on every mailbox — the providers of those accounts, so a screen can say
     * whether the user has one. Empty for a tool that needs no account.
     */
    default Set<String> connectionProviders(String toolName) { return Set.of(); }

    /** A way to try a connection out without a tool call; empty offers no test button. */
    default Optional<ConnectionTester> connectionTester() { return Optional.empty(); }

    /** Lets go of whatever this provider holds for one session; idempotent. */
    default void releaseSession(SessionId sessionId) {}

    /**
     * Builds the tool {@code request} names; empty when this provider makes none for it, such as a tool
     * that runs for a user only, asked for by nobody in particular.
     */
    Optional<Tool> create(ToolRequest request);
}
