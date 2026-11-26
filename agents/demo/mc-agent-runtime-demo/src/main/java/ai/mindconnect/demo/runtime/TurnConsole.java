package ai.mindconnect.demo.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;

import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.runtime.api.domain.InterruptionAnswer;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.api.domain.SessionEvent;
import ai.mindconnect.agent.runtime.api.domain.SessionStreamEvent;
import ai.mindconnect.agent.runtime.api.domain.TurnId;
import ai.mindconnect.agent.runtime.api.domain.TurnRequest;
import ai.mindconnect.agent.runtime.api.port.in.Subscription;

/**
 * Asks a question in a session and waits for the answer on the session's stream,
 * printing what the turn reports on the way — and what its sub-agents do, marked
 * as theirs. When the turn stops to ask for an approval, the approver answers and
 * the turn resumes.
 */
final class TurnConsole {

    /** Answers a tool call that waits for approval. */
    @FunctionalInterface
    interface Approver {
        InterruptionAnswer answer(TurnInterruptionEvent.ApprovalRequested request);
    }

    private TurnConsole() {
    }

    /** For a turn that is not to be asked anything: an approval request is refused. */
    static void ask(LocalAgentRuntime runtime, Session session, String question) {
        ask(runtime, session, question, request -> InterruptionAnswer.reject(request.requestId(), "nobody to ask"));
    }

    static void ask(LocalAgentRuntime runtime, Session session, String question, Approver approver) {
        System.out.println("> " + question);
        LinkedBlockingQueue<SessionEvent> stops = new LinkedBlockingQueue<>();
        List<TurnInterruptionEvent.ApprovalRequested> asked = new ArrayList<>();
        try (Subscription following = runtime.sessionService().stream(session.id(), true,
                event -> print(event, session, stops))) {
            TurnId turn = runtime.turns().submit(TurnRequest.text(session.id(), question));
            while (true) {
                SessionEvent stop = take(stops);
                switch (stop.known()) {
                    case TurnInterruptionEvent.ApprovalRequested request -> asked.add(request);
                    case SessionStreamEvent.Waiting waiting -> {
                        List<InterruptionAnswer> answers = asked.stream().map(approver::answer).toList();
                        asked.clear();
                        runtime.turns().resume(turn, answers);
                    }
                    case SessionStreamEvent.Done done -> {
                        System.out.println("\n[" + done.status() + "]\n");
                        return;
                    }
                    case SessionStreamEvent.Error error -> throw new IllegalStateException(error.message());
                    default -> { }
                }
            }
        }
    }

    private static void print(SessionEvent event, Session session, LinkedBlockingQueue<SessionEvent> stops) {
        boolean own = event.sessionId().equals(session.id()) && !event.ofSubAgent();
        String who = own ? "" : "    (sub-agent) ";
        switch (event.known()) {
            case TurnStreamEvent.TextDelta delta when own -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call ->
                    System.out.println(who + "  calls " + call.toolName() + " " + shortened(call.arguments().toString()));
            case TurnStreamEvent.ToolCallResult result ->
                    System.out.println(who + "  " + result.toolName() + " -> " + shortened(result.result()));
            case TurnStreamEvent.ToolCallFailed failed ->
                    System.out.println(who + "  " + failed.toolName() + " failed: " + shortened(failed.error()));
            case SessionStreamEvent.SubAgentStarted started ->
                    System.out.println("  hands over to " + started.agentName());
            case TurnInterruptionEvent.ApprovalRequested ignored when own -> stops.add(event);
            case SessionStreamEvent.Waiting ignored when own -> stops.add(event);
            case SessionStreamEvent.Done ignored when own -> stops.add(event);
            case SessionStreamEvent.Error ignored when own -> stops.add(event);
            default -> { }
        }
    }

    private static SessionEvent take(LinkedBlockingQueue<SessionEvent> stops) {
        try {
            return stops.take();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the turn", e);
        }
    }

    private static String shortened(String text) {
        String line = text.replaceAll("\\s+", " ").strip();
        return line.length() <= 140 ? line : line.substring(0, 140) + " …";
    }
}
