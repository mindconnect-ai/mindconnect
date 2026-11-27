package ai.mindconnect.demo.sdk;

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
import ai.mindconnect.agent.sdk.AgentRuntime;

/**
 * Asks a question in a session and waits for the answer on the session's stream,
 * printing what the turn reports on the way. When the turn stops to ask for an
 * approval, the approver answers once the turn waits, and the turn resumes.
 */
final class SdkTurnConsole {

    /** Answers a tool call that waits for approval. */
    @FunctionalInterface
    interface Approver {
        InterruptionAnswer answer(TurnInterruptionEvent.ApprovalRequested request);
    }

    private SdkTurnConsole() {
    }

    /** For a turn that is not to be asked anything: an approval request is refused. */
    static void ask(AgentRuntime runtime, Session session, String question) {
        ask(runtime, session, question, request -> InterruptionAnswer.reject(request.requestId(), "nobody to ask"));
    }

    static void ask(AgentRuntime runtime, Session session, String question, Approver approver) {
        System.out.println("> " + question);
        LinkedBlockingQueue<SessionEvent> stops = new LinkedBlockingQueue<>();
        List<TurnInterruptionEvent.ApprovalRequested> asked = new ArrayList<>();
        try (Subscription following = runtime.sessions().stream(session.id(), false, event -> print(event, stops))) {
            TurnId turn = runtime.turns().submit(TurnRequest.text(session.id(), question));
            while (true) {
                SessionEvent stop = take(stops);
                switch (stop.known()) {
                    case TurnInterruptionEvent.ApprovalRequested request -> asked.add(request);
                    case SessionStreamEvent.Waiting waiting -> {
                        runtime.turns().resume(turn, asked.stream().map(approver::answer).toList());
                        asked.clear();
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

    private static void print(SessionEvent event, LinkedBlockingQueue<SessionEvent> stops) {
        switch (event.known()) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call -> System.out.println("  calls " + call.toolName() + " " + call.arguments());
            case TurnStreamEvent.ToolCallFailed failed -> System.out.println("  " + failed.toolName() + " failed: " + failed.error());
            case TurnInterruptionEvent.ApprovalRequested ignored -> stops.add(event);
            case SessionStreamEvent.Waiting ignored -> stops.add(event);
            case SessionStreamEvent.Done ignored -> stops.add(event);
            case SessionStreamEvent.Error ignored -> stops.add(event);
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
}
