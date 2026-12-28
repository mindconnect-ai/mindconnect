package ai.mindconnect.agent.tool.domain;

import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.plugin.hook.HookPoint;

/**
 * The place a plugin attaches to for every tool call a user's request makes, whoever makes it: a
 * turn of a session, or a caller that has no conversation. A guard that must hold for both stands
 * here; what needs the session, the agent or the turn stands at the session's own hook for tool calls.
 */
public final class ToolHook {

    /** A tool is run. A {@code before} hook that stops it answers in the tool's place. */
    public static final HookPoint<ToolExecution, ToolOutput> CALL = HookPoint.of("tool.execution");

    private ToolHook() {
    }
}
