package ai.mindconnect.agent.protocol.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.protocol.IncompleteReason;
import ai.mindconnect.agent.protocol.Response;
import ai.mindconnect.agent.protocol.ResponseStatus;
import ai.mindconnect.agent.protocol.Session;
import ai.mindconnect.agent.protocol.api.ResponseRequest;
import ai.mindconnect.agent.protocol.item.ConversationItem;
import ai.mindconnect.agent.protocol.item.ConversationItemRecord;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;

/**
 * A turn that waits for an approval ends its response INCOMPLETE with an InterruptionRequest item;
 * the InterruptionResponse as the next input continues the same turn as a new response.
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class AgentRuntimeBackendApprovalTest {

    private static final String ECHO = "guarded_echo";

    private final List<String> runs = new CopyOnWriteArrayList<>();
    private BackendFixture fixture;
    private AgentRuntimeBackend backend;

    @BeforeEach
    void setUp() {
        fixture = new BackendFixture(List.of(new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition(ECHO, "Echoes the text.",
                        Map.of("type", "object", "properties", Map.of("text", Map.of("type", "string"))));
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                runs.add(String.valueOf(call.arguments().get("text")));
                return ToolOutput.ok("ECHO");
            }
        }));
        fixture.agent(AgentDefinition.builder()
                .name("guarded")
                .description("Asks first.")
                .instructions("You ask first.")
                .model("any")
                .toolBindings(List.of(new ToolBinding(ECHO, false, Map.of("needsApproval", true))))
                .maxRounds(5)
                .build());
        // Calls the guarded tool once, then answers "done".
        fixture.says(TurnMessage.toolCalls(List.of(ToolCall.of("c1", ECHO, Map.of("text", "hi")))),
                TurnMessage.assistant("done"));
        backend = fixture.backend(() -> UserId.of("alice"));
    }

    @AfterEach
    void tearDown() {
        fixture.close();
    }

    @Test
    void theResponseEndsIncompleteAndTheAnswerContinuesTheTurn() {
        Session session = backend.sessions().open("guarded");

        Response waiting = backend.responses().create(ResponseRequest.text(session.id(), "go"));

        assertThat(waiting.status()).isEqualTo(ResponseStatus.INCOMPLETE);
        assertThat(waiting.incompleteReason()).isEqualTo(IncompleteReason.WAITING_FOR_ANSWER);
        ConversationItem.InterruptionRequest request = approvalIn(waiting);
        assertThat(request.kind()).isEqualTo(ConversationItem.InterruptionRequest.TOOL_APPROVAL);
        assertThat(request.toolName()).isEqualTo(ECHO);
        assertThat(request.details()).containsEntry("arguments", Map.of("text", "hi"));
        assertThat(runs).isEmpty();

        Response done = backend.responses().create(
                ResponseRequest.approval(session.id(), request.requestId(), true));

        assertThat(done.status()).isEqualTo(ResponseStatus.COMPLETED);
        assertThat(done.id()).isNotEqualTo(waiting.id());
        assertThat(done.metadata().get("mc.turnId")).isEqualTo(waiting.metadata().get("mc.turnId"));
        assertThat(done.outputText()).isEqualTo("done");
        assertThat(runs).containsExactly("hi");
    }

    @Test
    void aDeniedCallDoesNotRun() {
        Session session = backend.sessions().open("guarded");
        Response waiting = backend.responses().create(ResponseRequest.text(session.id(), "go"));

        Response done = backend.responses().create(
                ResponseRequest.approval(session.id(), approvalIn(waiting).requestId(), false));

        assertThat(done.status()).isEqualTo(ResponseStatus.COMPLETED);
        assertThat(runs).isEmpty();
    }

    @Test
    void aReplyInWordsToAnApprovalIsRefusedAndTheCallStillWaits() {
        Session session = backend.sessions().open("guarded");
        Response waiting = backend.responses().create(ResponseRequest.text(session.id(), "go"));
        String request = approvalIn(waiting).requestId();

        assertThatThrownBy(() -> backend.responses().create(ResponseRequest.reply(session.id(), request, "go ahead")))
                .isInstanceOf(RuntimeBackendException.class).hasMessageContaining("asks for a decision");
        assertThat(runs).isEmpty();

        backend.responses().create(ResponseRequest.approval(session.id(), request, true));
        assertThat(runs).containsExactly("hi");
    }

    @Test
    void theQuestionOfACallIsNoItemOfTheConversation() {
        Session session = backend.sessions().open("guarded");
        Response waiting = backend.responses().create(ResponseRequest.text(session.id(), "go"));
        backend.responses().create(ResponseRequest.approval(session.id(), approvalIn(waiting).requestId(), true));

        assertThat(backend.conversations().items(session.conversationId(), 0, 50))
                .extracting(entry -> entry.item().getClass().getSimpleName())
                .containsExactly("Message", "FunctionCall", "Message", "FunctionCallOutput", "Message");
    }

    @Test
    void anAnswerToNoOpenRequestIsRefused() {
        Session session = backend.sessions().open("guarded");

        assertThatThrownBy(() -> backend.responses().create(
                ResponseRequest.approval(session.id(), "no-such-call", true)))
                .isInstanceOf(RuntimeBackendException.class)
                .hasMessageContaining("no-such-call");
    }

    @Test
    void aQuestionToTheUserEndsTheResponseIncompleteAndTheReplyInWordsIsTheCallsResult() {
        fixture.agent(AgentDefinition.builder()
                .name("asking")
                .description("Asks the user.")
                .instructions("You ask the user.")
                .model("any")
                .toolBindings(List.of(ToolBinding.of("ask_user")))
                .maxRounds(5)
                .build());
        fixture.says("You ask the user.", () -> TurnMessage.toolCalls(
                List.of(ToolCall.of("q1", "ask_user", Map.of("question", "Which city?")))));
        fixture.says("You ask the user.", () -> TurnMessage.assistant("Berlin it is."));
        Session session = backend.sessions().open("asking");

        Response waiting = backend.responses().create(ResponseRequest.text(session.id(), "Weather?"));

        assertThat(waiting.status()).isEqualTo(ResponseStatus.INCOMPLETE);
        assertThat(waiting.incompleteReason()).isEqualTo(IncompleteReason.WAITING_FOR_ANSWER);
        ConversationItem.InterruptionRequest request = approvalIn(waiting);
        assertThat(request.kind()).isEqualTo("user_input");
        assertThat(request.requestId()).isEqualTo("q1");
        assertThat(request.toolName()).isEqualTo("ask_user");
        assertThat(request.details()).containsEntry("question", "Which city?");

        assertThatThrownBy(() -> backend.responses().create(ResponseRequest.approval(session.id(), "q1", true)))
                .as("a decision is no answer to a question, which stays open")
                .isInstanceOf(RuntimeBackendException.class).hasMessageContaining("q1");
        Response done = backend.responses().create(ResponseRequest.reply(session.id(), "q1", "Berlin"));

        assertThat(done.status()).isEqualTo(ResponseStatus.COMPLETED);
        assertThat(done.outputText()).isEqualTo("Berlin it is.");
        assertThat(backend.conversations().items(session.conversationId(), 0, 50))
                .extracting(ConversationItemRecord::item)
                .filteredOn(ConversationItem.FunctionCallOutput.class::isInstance)
                .singleElement().extracting(item -> ((ConversationItem.FunctionCallOutput) item).output())
                .isEqualTo("Berlin");
    }

    @Test
    void aRejectionCarriesItsNoteToTheModel() {
        Session session = backend.sessions().open("guarded");
        Response waiting = backend.responses().create(ResponseRequest.text(session.id(), "go"));

        backend.responses().create(new ResponseRequest(session.id(), List.of(new ConversationItem.InterruptionResponse(
                approvalIn(waiting).requestId(), false, false, "Not on Fridays", null)), false, List.of()));

        assertThat(backend.conversations().items(session.conversationId(), 0, 50))
                .extracting(ConversationItemRecord::item)
                .filteredOn(ConversationItem.FunctionCallOutput.class::isInstance)
                .singleElement().extracting(item -> ((ConversationItem.FunctionCallOutput) item).output())
                .asString().contains("Not on Fridays");
        assertThat(runs).isEmpty();
    }

    private static ConversationItem.InterruptionRequest approvalIn(Response response) {
        return response.output().stream()
                .map(ConversationItemRecord::item)
                .filter(ConversationItem.InterruptionRequest.class::isInstance)
                .map(ConversationItem.InterruptionRequest.class::cast)
                .findFirst().orElseThrow();
    }
}
