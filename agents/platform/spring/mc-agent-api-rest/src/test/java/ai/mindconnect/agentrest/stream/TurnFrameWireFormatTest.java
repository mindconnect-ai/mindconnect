package ai.mindconnect.agentrest.stream;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import ai.mindconnect.agent.loop.domain.TurnOutcome.IncompleteReason;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent.ApprovalResolved.Resolution;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.view.TurnEventViewMapper;

/**
 * The frames a client reads on the wire, pinned: a fixed sequence of what the runtime reports of a
 * turn and of a sub-agent it starts, and the JSON each event becomes — or {@code -} for an event that
 * is no frame. The golden file is the contract with clients; it changes only with the wire format.
 */
class TurnFrameWireFormatTest {

    private static final SessionId SESSION = SessionId.of("s1");
    private static final SessionId CHILD = SessionId.of("child");
    private static final TurnId TURN = TurnId.of("t1");
    private static final TurnId SUB_TURN = TurnId.of("t2");

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void every_runtime_event_becomes_the_frame_the_golden_file_holds() throws IOException {
        List<String> lines = new ArrayList<>();
        for (SessionEvent event : events()) {
            Optional<TurnFrame> frame = frame(event);
            lines.add(event.kind() + " " + event.turnId().map(TurnId::value).orElse("-") + ": "
                    + (frame.isPresent() ? mapper.writeValueAsString(frame.get()) : "-"));
        }
        lines.add("error frame: " + mapper.writeValueAsString(TurnFrame.error("The model is unreachable.")));

        assertThat(String.join("\n", lines) + "\n").isEqualTo(golden());
    }

    private static Optional<TurnFrame> frame(SessionEvent event) {
        return new TurnEventViewMapper(TURN).view(event).map(TurnFrame::from);
    }

    private static List<SessionEvent> events() {
        return List.of(
                own(new TurnStreamEvent.AskingLlm()),
                own(new TurnStreamEvent.Thinking("Which files first?")),
                own(new TurnStreamEvent.TextDelta("Let me look.")),
                own(new TurnStreamEvent.ToolCallStarted("c1", "bash", Map.of("command", "ls"), 0)),
                own(new TurnStreamEvent.ToolCallStarted("c2", "read_file", Map.of("path", "a.txt"), 1)),
                own(new TurnStreamEvent.ToolCallResult("c1", "bash", "a.txt")),
                own(new TurnStreamEvent.ToolCallFailed("c2", "read_file", "no such file")),
                own(new SessionStreamEvent.SubAgentStarted("explorer", Optional.empty())),
                sub(new SessionStreamEvent.SubAgentStarted("explorer", Optional.of("this project"))),
                sub(new TurnStreamEvent.AskingLlm()),
                sub(new TurnStreamEvent.Thinking("Search the tree.")),
                sub(new TurnStreamEvent.TextDelta("Found it.")),
                sub(new TurnStreamEvent.ToolCallStarted("c3", "grep", Map.of("pattern", "main"), 0)),
                sub(new TurnStreamEvent.ToolCallStarted("c4", "glob", Map.of("pattern", "*.java"), 1)),
                sub(new TurnStreamEvent.ToolCallResult("c3", "grep", "Main.java")),
                sub(new TurnStreamEvent.ToolCallFailed("c4", "glob", "timed out")),
                sub(new TurnInterruptionEvent.ApprovalRequested("c5", "bash", Map.of("command", "rm x"), SessionId.of("child"),
                        TurnId.of("t2"), true)),
                own(new TurnInterruptionEvent.ApprovalRequested("c6", "write_file", Map.of("path", "b.txt"), null,
                        TurnId.of("t1"), true)),
                sub(new TurnInterruptionEvent.InputRequested("c7", "question", "ask_user", Map.of("text", "Why?"))),
                sub(new SessionStreamEvent.Waiting()),
                sub(new SessionStreamEvent.ApprovalResolved("c5", null, TurnId.of("t2"), Resolution.TIMED_OUT)),
                own(new SessionStreamEvent.ApprovalResolved("c6", SessionId.of("s1"), TurnId.of("t1"), Resolution.APPROVED)),
                sub(new SessionStreamEvent.Resumed()),
                sub(new SessionStreamEvent.Steered("m0", "Not there.")),
                sub(new TurnStreamEvent.TurnUsage(3, 4, 0, 0)),
                sub(new SessionStreamEvent.Done(TurnStatus.COMPLETED, "Found it.", Optional.empty(), Optional.empty())),
                sub(new SessionStreamEvent.Failed(new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "broken"))),
                own(new SessionStreamEvent.SubAgentDone("explorer", "ignored")),
                sub(new SessionStreamEvent.SubAgentDone("explorer", "Main.java holds it.")),
                new SessionEvent("review.started", SESSION, Optional.of(TURN), Optional.empty(), Map.of("reviewer", "critic")),
                SessionEvent.of(SESSION, Optional.empty(), Optional.empty(), new TurnStreamEvent.TextDelta("no turn")),
                own(new SessionStreamEvent.Steered("m1", "Skip vendor C.")),
                own(new SessionStreamEvent.Cancelled("cancelled")),
                own(new TurnStreamEvent.TurnUsage(120, 45, 0, 0)),
                own(new SessionStreamEvent.Failed(new TurnFailure(TurnFailure.Kind.OTHER, "The model is unreachable."))),
                own(new SessionStreamEvent.Done(TurnStatus.INCOMPLETE, "", Optional.of(IncompleteReason.MAX_OUTPUT_TOKENS),
                        Optional.empty())),
                own(new SessionStreamEvent.Done(TurnStatus.COMPLETED, "So far.", Optional.empty(), Optional.of(5))),
                own(new SessionStreamEvent.Done(TurnStatus.COMPLETED, "Done.", Optional.empty(), Optional.empty())));
    }

    private static SessionEvent own(StreamEvent event) {
        return SessionEvent.of(SESSION, Optional.of(TURN), Optional.empty(), event);
    }

    private static SessionEvent sub(StreamEvent event) {
        return SessionEvent.of(CHILD, Optional.of(SUB_TURN), Optional.of(TURN), event);
    }

    private static String golden() throws IOException {
        try (InputStream in = TurnFrameWireFormatTest.class.getResourceAsStream("/turn-frame-wire-format.txt")) {
            return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
