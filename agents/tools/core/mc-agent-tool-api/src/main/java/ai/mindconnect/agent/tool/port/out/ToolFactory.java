package ai.mindconnect.agent.tool.port.out;

import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolVariable;

import java.util.Optional;

/**
 * One tool name, discovered via {@link java.util.ServiceLoader}, bound once with
 * the {@link ToolEnvironment}, asked to create a tool per binding.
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

    String name();

    /** The rubric of a tool that names none. */
    String DEFAULT_GROUP = "general";

    /** Rubric under which this tool is shown in catalogs and pickers; lowercase. */
    default String group() { return DEFAULT_GROUP; }

    /** Called once after construction, before any {@link #create}. */
    default void bind(ToolEnvironment env) {}

    /** False when required configuration is missing, such as an API key. */
    default boolean isAvailable() { return true; }

    /**
     * What an unavailable factory lacks, said to whoever names its tool — such as the setting to set.
     * A factory that is unavailable for nobody's fault but its own may keep the default.
     */
    default String unavailableBecause() { return "the tool reports itself unavailable"; }

    /**
     * JSON-Schema-shaped description of the operator-level settings this tool
     * understands in {@link ToolBinding#overrides()}, which the model never sees,
     * so they are discoverable. The keys the framework reads itself
     * ({@link ToolBinding#forTool}, {@link ToolBinding#withFixedParameter},
     * {@link ToolBinding#withRequiredParameter}) are not listed.
     */
    default java.util.Map<String, Object> overridesSchema() { return java.util.Map.of(); }

    /**
     * The user variables this tool needs somebody to fill in, declared, not
     * read: the value still arrives through the {@code EnvVarResolver} chain at
     * call time. Not part of {@link #isAvailable()}: availability is decided
     * once at bind time, while whether a user is set up differs per user.
     */
    default java.util.List<ToolVariable> userVariables() { return java.util.List.of(); }

    /**
     * The account this tool runs on, when it runs on one: this says <em>that</em>
     * one is needed; <em>whose</em> is answered per call. A tool that declares
     * one should implement {@link ConnectedTool}.
     */
    default Optional<ConnectionSpec> connectionSpec() { return Optional.empty(); }

    /** A way to try a connection out without a tool call; empty offers no test button. */
    default java.util.Optional<ConnectionTester> connectionTester() { return java.util.Optional.empty(); }

    /**
     * Builds the tool for one binding, the agent's entry for this tool.
     * {@code caller} is empty where nobody calls in particular (a bare loop, a
     * catalog); a tool that works below a session's directory then falls back
     * to its configured base directory.
     */
    Tool create(ToolBinding binding, Optional<ToolCallScope> caller);
}
