package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.out.ChildSessionFactory;
import ai.mindconnect.agent.session.service.TurnAcceptor;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;

/**
 * Runs a tool call that a tool handed to other agents, as the call's task:
 * each agent's task becomes a turn in a new or continued sub-agent session,
 * as a child of the call's task, and their answers become the call's result.
 *
 * <p>A task for a sub-agent session whose turn is still running is steered
 * into that turn and not waited for: waiting would hold the turn agent's turn
 * on a turn that may itself wait for the turn agent.
 *
 * <p>A task handed on in the background is a turn of its own in its sub-agent
 * session and no child of the call: the call is over at once and the answer
 * is said into the caller's session once the turn has ended.
 *
 * <p>What the result needs after a restart is in the task's state: the agents,
 * their sessions and which tasks were steered, each in the order of the tasks.
 */
final class DelegatedCallDispatcher {

    /** In the task's state: the agents its call was handed to, in the order of the tasks. */
    private static final String DELEGATED_TO = "delegatedTo";
    /** In the task's state: the name of each task's sub-agent session, in the order of the tasks. */
    private static final String DELEGATED_SESSIONS = "delegatedSessions";
    /** In the task's state: the positions of the tasks steered into a running turn; they have no turn below the call. */
    private static final String STEERED = "steered";
    /** In the task's state: since when the call runs, kept while it waits for its sub-agents. */
    private static final String RAN_SINCE = "ranSince";
    /**
     * How the result names a sub-agent's session: a line of the platform's before the answer, for the
     * model to pass to send_to_agent. The answer after it stays word for word what the sub-agent said.
     */
    static final String SESSION_HEADER = "[sub-agent session %s]";
    /** What a call that started its sub-agent in the background returns under the session line. */
    static final String STARTED_IN_BACKGROUND = "Started in the background. Its answer arrives as a message when "
            + "it finishes; use send_to_agent with that name to add instructions meanwhile.";

    private final Supplier<Optional<ChildSessionFactory>> childSessionFactory;
    private final TurnAcceptor acceptor;
    private final DefaultTurnService turnService;
    private final TurnTaskMapper turnTaskMapper;
    private final BackgroundTurnReporter backgroundTurnReporter;

    /** @param childSessionFactory who opens the sessions; empty where nobody offers sub-agents */
    DelegatedCallDispatcher(Supplier<Optional<ChildSessionFactory>> childSessionFactory, TurnAcceptor acceptor,
                            DefaultTurnService turnService, TurnTaskMapper turnTaskMapper,
                            BackgroundTurnReporter backgroundTurnReporter) {
        this.childSessionFactory = childSessionFactory;
        this.acceptor = acceptor;
        this.turnService = turnService;
        this.turnTaskMapper = turnTaskMapper;
        this.backgroundTurnReporter = backgroundTurnReporter;
    }

    /**
     * Starts the turns the call asks for and steers what goes into a running one.
     *
     * @return the call's result when it started no turn to wait for; empty while it waits for the
     *         turns it started
     */
    Optional<ToolOutput.Completed> delegate(ToolOutput.Delegated handedOn, ToolCallWorker.Execution execution) {
        List<AgentTask> tasks = handedOn.agentTasks();
        TaskContext taskContext = execution.taskContext();
        String callId = execution.call().callId();
        AgentContext caller = execution.caller();
        try {
            List<Session> children = sessionsOf(tasks, callId, caller);
            if (tasks.size() == 1 && tasks.getFirst().background()) {
                return inBackground(taskContext, tasks.getFirst(), children.getFirst(), caller);
            }
            // Accepted one by one before any is started or steered: a request that is refused starts none.
            TreeMap<Integer, TurnAcceptor.Accepted> accepted = new TreeMap<>();
            TreeMap<Integer, Turn> running = new TreeMap<>();
            for (int i = 0; i < tasks.size(); i++) {
                Optional<Turn> underway = tasks.get(i).continuesSession()
                        ? turnService.unfinishedTurn(children.get(i).id()) : Optional.empty();
                if (underway.isPresent()) {
                    running.put(i, underway.get());
                } else {
                    accepted.put(i, accept(tasks.get(i), children.get(i)));
                }
            }
            List<Integer> steered = new ArrayList<>();
            running.forEach((position, turn) -> {
                if (turnService.steer(turn.id(), List.of(ContentPart.text(tasks.get(position).task()))) == Steering.ACCEPTED) {
                    steered.add(position);
                } else {
                    // The turn ended meanwhile: the message is a turn of its own after all.
                    accepted.put(position, accept(tasks.get(position), children.get(position)));
                }
            });
            List<String> names = tasks.stream().map(AgentTask::agentName).toList();
            List<String> sessionNames = children.stream()
                    .map(child -> child.subAgentSessionName().orElse("null")).toList();
            taskContext.updateState(Map.of(DELEGATED_TO, names, DELEGATED_SESSIONS, sessionNames,
                    STEERED, List.copyOf(steered), RAN_SINCE, execution.since().toString()));
            accepted.values().forEach(turn -> taskContext.submitChild(turnTaskMapper.submission(turn,
                    turnService.lineUp(turn.turn()), CallerBoundWorker.callerOf(taskContext.task()), Optional.empty())));
            return accepted.isEmpty()
                    ? Optional.of(new ToolOutput.Completed(result(names, sessionNames, Set.copyOf(steered), List.of()), false))
                    : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.of(new ToolOutput.Completed("Error: " + e.getMessage(), true));
        }
    }

    /**
     * Starts the task as a turn of its own in its session, submitted as a user's turn is, and has
     * its end reported into the caller's session; the call is over at once.
     */
    private Optional<ToolOutput.Completed> inBackground(TaskContext taskContext, AgentTask task, Session child, AgentContext caller) {
        String sessionName = child.subAgentSessionName().orElse("null");
        TurnId started = turnService.submitInBackground(new TurnRequest(child.id(),
                List.of(new ContentPart.Text(task.task())), Map.of()), caller.turnId());
        backgroundTurnReporter.watch(started, sessionName, caller.session().id(),
                CallerBoundWorker.callerOf(taskContext.task()));
        return Optional.of(new ToolOutput.Completed(
                SESSION_HEADER.formatted(sessionName) + "\n\n" + STARTED_IN_BACKGROUND, false));
    }

    /** Whether a turn the call started still works: the call waits for it. */
    boolean waitsForSubAgents(TaskContext taskContext) {
        return taskContext.children().stream().anyMatch(child -> !child.status().terminal());
    }

    /** Since when the call of this task runs, as it was kept when the call was handed on. */
    static Instant ranSince(TaskContext taskContext) {
        return Instant.parse((String) taskContext.task().state().get(RAN_SINCE));
    }

    /**
     * The turns' answers are the call's result: the one answer as it is,
     * several under the names of their agents, each with the session it
     * came from. A turn that ended without an answer is an error the model
     * reads; the call failed when all did and none was steered. Empty for a call that started no
     * turn, which has no such result.
     */
    Optional<ToolOutput.Completed> delegatedResult(TaskContext taskContext) {
        List<TaskRecord> children = taskContext.children();
        if (children.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> state = taskContext.task().state();
        Set<Integer> steered = state.get(STEERED) instanceof List<?> kept
                ? kept.stream().map(position -> ((Number) position).intValue()).collect(Collectors.toSet()) : Set.of();
        String result = result(strings(state.get(DELEGATED_TO)), strings(state.get(DELEGATED_SESSIONS)), steered,
                children);
        return Optional.of(new ToolOutput.Completed(result,
                steered.isEmpty() && children.stream().noneMatch(DelegatedCallDispatcher::answered)));
    }

    /**
     * The session of each task, in the order of the tasks: the caller's sub-agent session it
     * continues, found by name first, or one opened for it — all of them or none.
     */
    private List<Session> sessionsOf(List<AgentTask> tasks, String callId, AgentContext caller) {
        ChildSessionFactory factory = childSessionFactory.get()
                .orElseThrow(() -> new IllegalArgumentException("nothing here can run other agents"));
        Session[] children = new Session[tasks.size()];
        List<AgentTask> fresh = new ArrayList<>();
        for (int i = 0; i < tasks.size(); i++) {
            if (tasks.get(i).continuesSession()) {
                children[i] = factory.subAgentSession(tasks.get(i).sessionName(), caller.session());
            } else {
                fresh.add(tasks.get(i));
            }
        }
        Iterator<Session> opened = fresh.isEmpty() ? Collections.emptyIterator()
                : factory.open(fresh, caller.agent(), caller.session(), callId).iterator();
        for (int i = 0; i < children.length; i++) {
            if (children[i] == null) {
                children[i] = opened.next();
            }
        }
        return List.of(children);
    }

    private TurnAcceptor.Accepted accept(AgentTask task, Session child) {
        return acceptor.accept(new TurnRequest(child.id(), List.of(new ContentPart.Text(task.task())), Map.of()));
    }

    /** Each task's answer in the order of the tasks; the children are the turns of the tasks not steered. */
    private static String result(List<String> names, List<String> sessionNames, Set<Integer> steered,
                                 List<TaskRecord> children) {
        List<String> answers = new ArrayList<>();
        Iterator<TaskRecord> child = children.iterator();
        for (int i = 0; i < steered.size() + children.size(); i++) {
            String answer = steered.contains(i)
                    ? "The message was delivered into the running turn of sub-agent "
                            + (i < names.size() ? names.get(i) : "") + "; its result comes with the call that "
                            + "started that turn."
                    : answerOf(child.next());
            answers.add(i < sessionNames.size()
                    ? SESSION_HEADER.formatted(sessionNames.get(i)) + "\n\n" + answer : answer);
        }
        return ToolOutput.Delegated.together(names, answers);
    }

    private static List<String> strings(Object kept) {
        return kept instanceof List<?> list ? list.stream().map(String::valueOf).toList() : List.of();
    }

    private static boolean answered(TaskRecord child) {
        return child.status() == TaskStatus.COMPLETED
                && TurnStatus.COMPLETED.name().equals(child.state().get(TurnTaskMapper.STATUS));
    }

    /**
     * The sub-agent's answer — with a note when it reached its round cap, as its work may be unfinished —
     * or an error the model reads for a turn that ended without one.
     */
    static String answerOf(TaskRecord child) {
        if (answered(child)) {
            return child.result() + TurnTaskMapper.roundCap(child).map(cap -> "\n\n(The agent answered at its round "
                    + "cap of " + cap + " tool rounds; what it says may be unfinished.)").orElse("");
        }
        Object status = child.status() == TaskStatus.COMPLETED
                ? child.state().get(TurnTaskMapper.STATUS) : child.status();
        return "Error: the agent did not finish its task (" + status + ")";
    }
}
