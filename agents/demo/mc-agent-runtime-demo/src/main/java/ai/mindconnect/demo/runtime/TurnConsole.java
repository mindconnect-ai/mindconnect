package ai.mindconnect.demo.runtime;

import java.util.concurrent.CompletableFuture;

import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.api.domain.SessionEvent;
import ai.mindconnect.agent.runtime.api.domain.SessionStreamEvent;
import ai.mindconnect.agent.runtime.api.domain.TurnRequest;
import ai.mindconnect.agent.runtime.api.port.in.Subscription;

/**
 * Asks a question in a session and waits for the answer on the session's stream,
 * printing what the turn reports on the way — and what its sub-agents do, marked
 * as theirs.
 */
final class TurnConsole {

    private TurnConsole() {
    }

    static void ask(LocalAgentRuntime runtime, Session session, String question) {
        System.out.println("> " + question);
        CompletableFuture<SessionStreamEvent.Done> done = new CompletableFuture<>();
        try (Subscription following = runtime.sessionService().stream(session.id(), true,
                event -> print(event, session, done))) {
            runtime.turns().submit(TurnRequest.text(session.id(), question));
            System.out.println("\n[" + done.join().status() + "]\n");
        }
    }

    private static void print(SessionEvent event, Session session, CompletableFuture<SessionStreamEvent.Done> done) {
        boolean own = event.sessionId().equals(session.id()) && !event.ofSubAgent();
        String who = own ? "" : "    (sub-agent) ";
        switch (event.known()) {
            case TurnStreamEvent.TextDelta delta when own -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call ->
                    System.out.println(who + "  calls " + call.toolName() + " " + shortened(call.arguments().toString()));
            case TurnStreamEvent.ToolCallResult result ->
                    System.out.println(who + "  " + result.toolName() + " -> " + shortened(result.result()));
            case SessionStreamEvent.SubAgentStarted started ->
                    System.out.println("  hands over to " + started.agentName());
            case SessionStreamEvent.Done end when own -> done.complete(end);
            case SessionStreamEvent.Error error when own ->
                    done.completeExceptionally(new IllegalStateException(error.message()));
            default -> { }
        }
    }

    private static String shortened(String text) {
        String line = text.replaceAll("\\s+", " ").strip();
        return line.length() <= 140 ? line : line.substring(0, 140) + " …";
    }
}
