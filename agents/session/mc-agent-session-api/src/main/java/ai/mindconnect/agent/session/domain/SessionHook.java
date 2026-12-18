package ai.mindconnect.agent.session.domain;

import java.util.List;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.plugin.hook.HookPoint;

/**
 * The places in a turn a plugin may attach to. The turn service runs each of
 * them and knows nothing of who listens: skills, permissions, memory, traces
 * and guards are all hooks at these points, which is why they need the API
 * and not the turn service.
 *
 * <p>In the order a turn passes them.
 */
public final class SessionHook {

    /** A turn is submitted. A {@code before} hook that stops it refuses the input. */
    public static final HookPoint<TurnInput, TurnAdmission> TURN_INPUT = HookPoint.of("turn.input");

    /**
     * The agent a turn runs as is settled, once, when the turn is accepted: the session's, with what an
     * {@code after} hook lays over it, such as the tools the session's user keeps. Every later hook of
     * the turn reads this agent as {@link AgentContext#agent()}.
     */
    public static final HookPoint<TurnAgentContext, AgentDefinition> TURN_AGENT = HookPoint.of("turn.agent");

    /** The agent's instructions are put together. An {@code after} hook adds to them. */
    public static final HookPoint<AgentContext, String> INSTRUCTIONS = HookPoint.of("instructions");

    /**
     * The tools for the next model call are chosen, starting from what the
     * agent names. An {@code after} hook takes tools away or adds its own.
     */
    public static final HookPoint<AgentContext, List<ToolDefinition>> TOOL_OFFER = HookPoint.of("tool.offer");

    /**
     * The model is asked — in a round of the turn, and wherever the session asks it on its own: a
     * title, a summary, a review ({@link ModelCall#purpose()} says which). A {@code before} hook may
     * rewrite the request — this is where memory works; an {@code around} hook may change the
     * request, the answer and, through the call's listener, what is streamed of it.
     */
    public static final HookPoint<ModelCall, LlmAnswer> MODEL_CALL = HookPoint.of("model.call");

    /** A tool is run. A {@code before} hook that stops it answers in the tool's place. */
    public static final HookPoint<ToolInvocation, ToolOutput> TOOL_CALL = HookPoint.of("tool.call");

    /**
     * A question of a tool call has its answer: told once for the answer that counts, after it is
     * written onto the question — somebody's or the approval time limit's; an answer that is not
     * delivered is not told. The output is the question as stored with its answer. For listeners:
     * nothing here changes or withdraws the answer, and a hook that fails is logged and the answer
     * stands. A rejected call reaches no {@link #TOOL_CALL}; this is where a rejection is seen.
     */
    public static final HookPoint<AnsweredInterruption, TurnMessage> INTERRUPTION_ANSWER =
            HookPoint.of("interruption.answer");

    /** The turn's final answer stands. An {@code after} hook may replace it. */
    public static final HookPoint<AgentContext, TurnMessage> ANSWER = HookPoint.of("answer");

    /** The turn is over, however it ended. For listeners. */
    public static final HookPoint<AgentContext, Turn> TURN_END = HookPoint.of("turn.end");

    private SessionHook() {
    }
}
