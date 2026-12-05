package ai.mindconnect.agent.tool.port.out;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.Optional;
import java.util.Set;

/**
 * A tool source serving several names from one registration, discovered and
 * bound like {@link ToolFactory}; {@link #toolNames()} is asked live on every lookup.
 */
public interface MultiToolProvider {

    /**
     * Tool names this provider serves <em>right now</em>: asked on every lookup,
     * so a provider backed by mutable data re-reads its source here rather than
     * caching at {@link #bind}. Keep it cheap and its order stable.
     */
    Set<String> toolNames();

    /**
     * The rubric its tools appear under in catalogs and, by convention, the
     * prefix of its tool names ({@code group() + "_" + localName}). Lowercase.
     */
    default String group() { return ToolFactory.DEFAULT_GROUP; }

    /**
     * A finer rubric within {@link #group()} for a provider that speaks for
     * several sources at once, such as one per MCP server, or null when the
     * tool has no such source (the default). Presentation only: tool names
     * stay unique across the registry.
     */
    default String subgroup(String toolName) { return null; }

    default void bind(ToolEnvironment env) {}

    /** False disables the entire bundle: neither its names nor {@link #create} are honoured. */
    default boolean isAvailable() { return true; }

    /** Lets go of whatever this provider holds for one session; idempotent. */
    default void releaseSession(SessionId sessionId) {}

    /**
     * The account this provider's tools run on; see
     * {@link ToolFactory#connectionSpec()}. Declared once for the bundle,
     * because one set of credentials is what its tools share.
     */
    default Optional<ConnectionSpec> connectionSpec() { return Optional.empty(); }

    /**
     * For a provider without a {@link #connectionSpec()} whose tools run on
     * accounts other sources declare — the mail tools on every mailbox — the
     * providers of those accounts, so a screen can say whether the user has
     * one. Empty for a tool that needs no account.
     */
    default Set<String> connectionProviders(String toolName) { return Set.of(); }

    /** A way to try a connection out without a tool call; empty offers no test button. */
    default Optional<ConnectionTester> connectionTester() { return Optional.empty(); }

    /**
     * Empty when the name is not served here, so the registry asks the next
     * provider. {@code caller} is empty where nobody calls in particular.
     */
    Optional<Tool> create(String toolName, ToolBinding binding, Optional<ToolCallScope> caller);
}
