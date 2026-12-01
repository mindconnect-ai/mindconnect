package ai.mindconnect.agent.loop.service;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.Tool;

/**
 * Hands one task to one of the agents there are. The tool only names agent
 * and task; whoever executes the call lets the agent do it — a loop of its
 * own, a turn in a session of its own — and that answer is the call's result.
 *
 * <p>Where agents run in sessions, the turn agent may name the sub-agent's
 * session, and the answer names it, so that {@code send_to_agent} can
 * continue it later. A loop keeps no sessions: it neither offers the name nor
 * takes one.
 */
final class RunAgentTool implements Tool {

    static final String NAME = "run_agent";
    static final String AGENT = "name";
    static final String MESSAGE = "message";
    static final String SESSION = "session";
    static final String BACKGROUND = "background";

    private static final String DESCRIPTION = "Delegates a task to a specialist agent and returns its answer. "
            + "Each starts with no memory of this chat, so put everything it needs in the message. NOT for "
            + "reading a file attached to this chat (vector_search) or a file you already have a path for "
            + "(file_read / document tools).";

    /**
     * What a description adds where agents run in sessions: the turn agent learns that the
     * sub-agent keeps its session under a name, so a rework request need not repeat the earlier text.
     */
    static final String CONTINUING = " Each answer comes under a line \"[sub-agent session <name>]\" that is not part of the "
            + "answer and names the sub-agent's session; to continue that sub-agent with what it already knows (a rework request that need not "
            + "repeat the earlier text), use send_to_agent with that name.";

    /** What run_agent's description adds where agents run in sessions: that it need not wait for the answer. */
    private static final String IN_BACKGROUND = " With \"background\": true the call returns at once and you go "
            + "on; the answer arrives later as a message under the same line. Cancelling your turn does not stop "
            + "a sub-agent working in the background.";

    private static final Map<String, Object> AGENT_PARAMETER = Map.of("type", "string",
            "description", "The name of the agent to call, e.g. \"web-researcher\" or \"file-finder\"");

    private static final Map<String, Object> MESSAGE_PARAMETER = Map.of("type", "string",
            "description", "The task or question to send to the agent");

    /** The optional name of a new sub-agent session, as run_agent and each task of run_agents take it. */
    static final Map<String, Object> SESSION_PARAMETER = Map.of("type", "string",
            "description", "Optional: a name for this sub-agent's new session, e.g. \"researcher-1\", unique "
                    + "among your sub-agents' sessions; without it one is made up");

    private static final Map<String, Object> BACKGROUND_PARAMETER = Map.of("type", "boolean",
            "description", "Optional: true to go on at once instead of waiting; the answer arrives later as a "
                    + "message. Default false");

    private static final Map<String, Object> PARAMETERS = Map.of(
            "type", "object",
            "properties", Map.of(AGENT, AGENT_PARAMETER, MESSAGE, MESSAGE_PARAMETER),
            "required", List.of(AGENT, MESSAGE));

    private static final Map<String, Object> PARAMETERS_IN_SESSIONS = Map.of(
            "type", "object",
            "properties", Map.of(AGENT, AGENT_PARAMETER, MESSAGE, MESSAGE_PARAMETER, SESSION, SESSION_PARAMETER,
                    BACKGROUND, BACKGROUND_PARAMETER),
            "required", List.of(AGENT, MESSAGE));

    private static final ToolDefinition DEFINITION = new ToolDefinition(NAME, DESCRIPTION, PARAMETERS);

    /** As an agent in a session gets it, before the names of whom it may call are added. */
    static final ToolDefinition DEFINITION_IN_SESSIONS = new ToolDefinition(NAME,
            DESCRIPTION + CONTINUING + IN_BACKGROUND, PARAMETERS_IN_SESSIONS);

    private final AgentResolver agentResolver;
    private final boolean inSessions;

    /** @param inSessions whether the caller runs agents in sessions, which are named and can be continued */
    RunAgentTool(AgentResolver agentResolver, boolean inSessions) {
        this.agentResolver = agentResolver;
        this.inSessions = inSessions;
    }

    /** With the names in it: a model reads a tool's description far more reliably than it calls list_agents. */
    @Override
    public ToolDefinition definition() {
        ToolDefinition unnamed = inSessions ? DEFINITION_IN_SESSIONS : DEFINITION;
        return new ToolDefinition(NAME, unnamed.description() + " Available to you: " + String.join(", ", names())
                + ".", unnamed.parametersSchema());
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        try {
            return ToolOutput.delegate(agentTask(call.arguments(), inBackground(call.arguments().get(BACKGROUND))));
        } catch (IllegalArgumentException e) {
            return ToolOutput.failed("Error: " + e.getMessage());
        }
    }

    /** Whether the caller runs agents in sessions, which are named and can be continued. */
    boolean inSessions() {
        return inSessions;
    }

    /**
     * The task as the model put it, checked against whom it may call before
     * anyone runs it: a wrong name is the model's to correct, so it reads who
     * there is. Whether a session name is still free is for whoever opens the
     * session to say; here only that sessions are kept at all.
     *
     * @param background whether the caller goes on without waiting for the answer
     * @throws IllegalArgumentException for a task without an agent or a
     *         message, for an agent there is none of, and for a session name
     *         where no sessions are kept
     */
    AgentTask agentTask(Map<?, ?> task, boolean background) {
        if (!(task.get(AGENT) instanceof String name) || name.isBlank()
                || !(task.get(MESSAGE) instanceof String message) || message.isBlank()) {
            throw new IllegalArgumentException("a task needs the agent's \"name\" and a \"message\"");
        }
        AgentDefinition agent = agentResolver.resolve(name).orElseThrow(() -> new IllegalArgumentException(
                "there is no agent named " + name + " you can call. Available to you: " + String.join(", ", names())));
        return new AgentTask(agent.name(), message, sessionName(task.get(SESSION)), false, background);
    }

    /**
     * Whether the model asked not to wait; absent and false are the same. Models write {@code "true"}
     * for {@code true} now and then.
     *
     * @throws IllegalArgumentException for {@code true} where no sessions are kept: a loop always waits
     */
    private boolean inBackground(Object background) {
        boolean asked = Boolean.TRUE.equals(background)
                || background instanceof String text && text.strip().equalsIgnoreCase("true");
        if (asked && !inSessions) {
            throw new IllegalArgumentException("sub-agents keep no sessions here, so none can work in the \""
                    + BACKGROUND + "\" while you go on; leave it out");
        }
        return asked;
    }

    /** A blank name counts as none: models fill optional parameters with empty strings. */
    private String sessionName(Object session) {
        if (session == null || session instanceof String text && text.isBlank()) {
            return null;
        }
        if (!inSessions) {
            throw new IllegalArgumentException("sub-agents keep no sessions here, so \"" + SESSION
                    + "\" names nothing; leave it out");
        }
        if (!(session instanceof String sessionName)) {
            throw new IllegalArgumentException("\"" + SESSION + "\" is a name, e.g. \"researcher-1\"");
        }
        return sessionName.strip();
    }

    private List<String> names() {
        return agentResolver.all().stream().map(AgentDefinition::name).toList();
    }
}
