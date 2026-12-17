package ai.mindconnect.agent.api.service.stream;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome.IncompleteReason;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent.ApprovalResolved.Resolution;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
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

    private static final TurnMessage APPROVAL = TurnMessage.interruption(ToolCall.of("c5", "bash", Map.of("command", "rm x")), Interruption.TOOL_APPROVAL,
            Map.of(Interruption.ARGUMENTS, Map.of("command", "rm x"))).inTurn(SUB_TURN);
    private static final TurnMessage QUESTION = TurnMessage.interruption(ToolCall.of("c7", "ask_user", Map.of("question", "Why?")), Interruption.USER_INPUT,
            Map.of(Interruption.QUESTION, "Why?")).inTurn(TURN);

    /** As the REST API's streams write a frame: without the fields its type does not use. */
    private final ObjectMapper mapper = new JsonMapperFactory(List.of(new IdJsonModule())).create()
            .setDefaultPropertyInclusion(JsonInclude.Include.NON_NULL);

    @Test
    void every_runtime_event_becomes_the_frame_the_golden_file_holds() throws IOException {
        List<String> lines = new ArrayList<>();
        for (Told told : told()) {
            lines.add(told.kind() + " " + told.turnId().map(TurnId::value).orElse("-") + ": "
                    + (told.frame().isPresent() ? mapper.writeValueAsString(told.frame().get()) : "-"));
        }
        lines.add("error frame: " + mapper.writeValueAsString(TurnFrame.error("The model is unreachable.")));

        assertThat(String.join("\n", lines) + "\n").isEqualTo(golden());
    }

    /** What the runtime tells — an event or a piece — under the name the golden file lists it by, and its frame. */
    private record Told(String kind, Optional<TurnId> turnId, Optional<TurnFrame> frame) {

        static Told of(TurnEvent event) {
            return new Told(event.kind(), event.turnId(), new TurnEventViewMapper(TURN).view(event).map(TurnFrame::from));
        }

        static Told of(TurnDelta delta) {
            return new Told(delta.kind() == TurnDelta.Kind.TEXT ? "text_delta" : "thinking", Optional.of(delta.turnId()),
                    Optional.of(TurnFrame.from(new TurnEventViewMapper(TURN).view(delta))));
        }
    }

    private static List<Told> told() {
        return List.of(
                own(new TurnStreamEvent.AskingLlm()),
                own(TurnDelta.Kind.THINKING, "Which files first?"),
                own(TurnDelta.Kind.TEXT, "Let me look."),
                own(new TurnStreamEvent.ToolCallStarted("c1", "bash", Map.of("command", "ls"))),
                own(new TurnStreamEvent.ToolCallStarted("c2", "read_file", Map.of("path", "a.txt"))),
                own(new TurnStreamEvent.ToolCallResult("c1", "bash", "a.txt", Optional.of(Duration.ofMillis(12)))),
                own(new TurnStreamEvent.ToolCallFailed("c2", "read_file", "no such file", Optional.empty())),
                own(new SessionStreamEvent.SubAgentStarted("explorer", Optional.empty())),
                sub(new SessionStreamEvent.SubAgentStarted("explorer", Optional.of("this project"))),
                sub(new TurnStreamEvent.AskingLlm()),
                sub(TurnDelta.Kind.THINKING, "Search the tree."),
                sub(TurnDelta.Kind.TEXT, "Found it."),
                sub(new TurnStreamEvent.ToolCallStarted("c3", "grep", Map.of("pattern", "main"))),
                sub(new TurnStreamEvent.ToolCallStarted("c4", "glob", Map.of("pattern", "*.java"))),
                sub(new TurnStreamEvent.ToolCallResult("c3", "grep", "Main.java", Optional.of(Duration.ofMillis(340)))),
                sub(new TurnStreamEvent.ToolCallFailed("c4", "glob", "timed out", Optional.of(Duration.ofSeconds(5)))),
                sub(new TurnStreamEvent.MessageWritten(APPROVAL)),
                sub(new TurnInterruptionEvent.ApprovalRequested("c5", "bash", Map.of("command", "rm x"), SessionId.of("child"),
                        TurnId.of("t2"), true)),
                own(new TurnStreamEvent.MessageWritten(QUESTION)),
                own(new TurnInterruptionEvent.InputRequested("c7", "user_input", "ask_user", Map.of("question", "Why?"))),
                sub(new SessionStreamEvent.Waiting()),
                sub(new TurnStreamEvent.MessageWritten(APPROVAL.withInterruptionAnswer("a1",
                        InterruptionAnswer.reject("c5", null), Instant.EPOCH, true))),
                sub(new SessionStreamEvent.ApprovalResolved("c5", null, TurnId.of("t2"), Resolution.TIMED_OUT)),
                own(new TurnStreamEvent.MessageWritten(QUESTION.withInterruptionAnswer("a2",
                        InterruptionAnswer.text("c7", "Because."), Instant.EPOCH, false))),
                sub(new SessionStreamEvent.Resumed()),
                sub(new SessionStreamEvent.Steered("m0", "Not there.")),
                sub(new TurnStreamEvent.TurnUsage(3, 4, 0, 0)),
                sub(new SessionStreamEvent.Done(TurnStatus.COMPLETED, "Found it.", Optional.empty(), Optional.empty())),
                sub(new SessionStreamEvent.Failed(new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "broken"))),
                own(new SessionStreamEvent.SubAgentDone("explorer", TurnStatus.COMPLETED, "ignored", null)),
                sub(new SessionStreamEvent.SubAgentDone("explorer", TurnStatus.COMPLETED, "Main.java holds it.", null)),
                sub(new SessionStreamEvent.SubAgentDone("critic", TurnStatus.FAILED, null, "The model is unreachable.")),
                Told.of(new TurnEvent("review.started", SESSION, Optional.of(TURN), Optional.empty(),
                        Map.of("reviewer", "critic"))),
                own(new SessionStreamEvent.Steered("m1", "Skip vendor C.")),
                own(new SessionStreamEvent.Cancelled("cancelled")),
                own(new TurnStreamEvent.TurnUsage(120, 45, 0, 0)),
                own(new SessionStreamEvent.Failed(new TurnFailure(TurnFailure.Kind.OTHER, "The model is unreachable."))),
                own(new SessionStreamEvent.Done(TurnStatus.INCOMPLETE, "", Optional.of(IncompleteReason.MAX_OUTPUT_TOKENS),
                        Optional.empty())),
                own(new SessionStreamEvent.Done(TurnStatus.COMPLETED, "So far.", Optional.empty(), Optional.of(5))),
                own(new SessionStreamEvent.Done(TurnStatus.COMPLETED, "Done.", Optional.empty(), Optional.empty())));
    }

    private static Told own(StreamEvent event) {
        return Told.of(TurnEvent.of(SESSION, Optional.of(TURN), Optional.empty(), event));
    }

    private static Told own(TurnDelta.Kind kind, String text) {
        return Told.of(new TurnDelta(kind, SESSION, TURN, Optional.empty(), text));
    }

    private static Told sub(StreamEvent event) {
        return Told.of(TurnEvent.of(CHILD, Optional.of(SUB_TURN), Optional.of(TURN), event));
    }

    private static Told sub(TurnDelta.Kind kind, String text) {
        return Told.of(new TurnDelta(kind, CHILD, SUB_TURN, Optional.of(TURN), text));
    }

    private static String golden() throws IOException {
        try (InputStream in = TurnFrameWireFormatTest.class.getResourceAsStream("/turn-frame-wire-format.txt")) {
            return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
