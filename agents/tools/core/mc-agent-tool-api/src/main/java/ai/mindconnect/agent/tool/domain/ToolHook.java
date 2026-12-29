package ai.mindconnect.agent.tool.domain;

import java.util.List;

import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.plugin.hook.HookPoint;

/**
 * The places a plugin attaches to for every tool call a user's request makes, whoever makes it: a
 * turn of a session, or a caller that has no conversation. A guard that must hold for both stands
 * here; what needs the session, the agent or the turn stands at the session's own hooks for tools.
 */
public final class ToolHook {

    /** A tool is run. A {@code before} hook that stops it answers in the tool's place. */
    public static final HookPoint<ToolExecution, ToolOutput> CALL = HookPoint.of("tool.execution");

    /**
     * Tools are listed for a caller outside a turn, which has its own offer, each under its own name
     * whatever name the caller offers it under. An {@code after} hook takes away what the caller may
     * not use.
     */
    public static final HookPoint<ToolCallScope, List<ToolDefinition>> LISTING = HookPoint.of("tool.listing");

    private ToolHook() {
    }
}
