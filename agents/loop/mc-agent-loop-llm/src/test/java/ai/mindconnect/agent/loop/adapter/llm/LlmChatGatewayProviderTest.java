package ai.mindconnect.agent.loop.adapter.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.ToolChoice;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelRequest;
import ai.mindconnect.llm.model.domain.FinishReason;
import ai.mindconnect.llm.model.domain.LlmCallEvent;
import ai.mindconnect.llm.model.domain.LlmContent;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.gateway.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.domain.MessageRole;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;

class LlmChatGatewayProviderTest {

    private static final ToolDefinition CLOCK = new ToolDefinition("current_time", "The time.", Map.of("type", "object"));

    @Test
    void asksTheChatWithInstructionsHistoryAndTools() {
        AtomicReference<LlmChatGatewayRequest> asked = new AtomicReference<>();
        LlmChatGateway chat = (request, handler, cancellation, listener) -> {
            asked.set(request);
            handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
        };
        List<TurnMessage> history = List.of(
                TurnMessage.user(List.of(new ContentPart.Text("What time is it?"))),
                TurnMessage.toolCalls(List.of(ToolCall.of("c1", "current_time", Map.of("zone", "UTC")))),
                TurnMessage.dispatched("c1"),
                TurnMessage.toolResult("c1", "current_time", "12:00", false));

        LlmChatModelGateway.of(chat, "mini").ask(new ModelRequest(TurnId.of("r1"), SessionId.of("s1"), new LlmPrompt(ModelSettings.NONE, "Be brief.", List.of(CLOCK), null, history), event -> { }, () -> false));

        LlmChatGatewayRequest request = asked.get();
        assertThat(request.configName()).isEqualTo("mini");
        assertThat(request.temperature()).as("no override: the config decides").isNull();
        assertThat(request.maxOutputTokens()).isNull();
        assertThat(request.tools()).containsExactly(ai.mindconnect.llm.model.domain.ToolDefinition.of(
                "current_time", "The time.", Map.of("type", "object")));
        assertThat(request.messages()).extracting(LlmMessage::role).containsExactly(
                MessageRole.SYSTEM, MessageRole.USER, MessageRole.ASSISTANT, MessageRole.TOOL);
        assertThat(request.messages().get(0).content()).isEqualTo("Be brief.");
        assertThat(request.messages().get(2).toolCalls())
                .containsExactly(new ai.mindconnect.llm.model.domain.ToolCall("c1", "current_time", Map.of("zone", "UTC")));
        assertThat(request.messages().get(3).toolCallId()).isEqualTo("c1");
        assertThat(request.messages().get(3).content()).isEqualTo("12:00");
        assertThat(request.toolChoice()).isEqualTo(ai.mindconnect.llm.model.domain.ToolChoice.AUTO);
    }

    @Test
    void a_prompt_that_allows_no_tool_still_offers_the_tools_and_says_none_may_be_called() {
        AtomicReference<LlmChatGatewayRequest> asked = new AtomicReference<>();
        LlmChatGateway chat = (request, handler, cancellation, listener) -> {
            asked.set(request);
            handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
        };

        LlmChatModelGateway.of(chat, "mini").ask(new ModelRequest(TurnId.of("r1"), SessionId.of("s1"), new LlmPrompt(ModelSettings.NONE,
                "", List.of(CLOCK), ToolChoice.NONE, List.of(TurnMessage.user("Hi"))), event -> { }, () -> false));

        assertThat(asked.get().tools()).hasSize(1);
        assertThat(asked.get().toolChoice()).isEqualTo(ai.mindconnect.llm.model.domain.ToolChoice.NONE);
    }

    @Test
    void sendsImagesAndDocumentsTheUserMessageCarriesInline() {
        AtomicReference<LlmChatGatewayRequest> asked = new AtomicReference<>();
        LlmChatGateway chat = (request, handler, cancellation, listener) -> asked.set(request);
        TurnMessage withMedia = TurnMessage.user(List.of(
                new ContentPart.Text("What is in these?"),
                ContentPart.Image.of(new ContentPart.MediaSource.Inline("aW1n", "image/png")),
                new ContentPart.Document(new ContentPart.MediaSource.Inline("cGRm", "application/pdf"), "a.pdf")));

        LlmChatModelGateway.of(chat, "mini").ask(new ModelRequest(TurnId.of("r1"), SessionId.of("s1"), new LlmPrompt(ModelSettings.NONE, "", List.of(), null, List.of(withMedia)), event -> { }, () -> false));

        assertThat(asked.get().messages().get(0).parts()).containsExactly(
                new LlmContent.Text("What is in these?"),
                new LlmContent.Image("aW1n", "image/png"),
                new LlmContent.Document("cGRm", "application/pdf", "a.pdf"));
    }

    @Test
    void aPartTheGatewayCannotTakeFailsTheCall() {
        LlmChatGateway chat = (request, handler, cancellation, listener) -> { };
        TurnMessage byUrl = TurnMessage.user(List.of(
                ContentPart.Image.of(new ContentPart.MediaSource.Url("https://example.com/cat.png"))));
        LlmChatModelGateway provider = LlmChatModelGateway.of(chat, "mini");

        assertThatThrownBy(() -> provider.ask(new ModelRequest(TurnId.of("r1"), SessionId.of("s1"), new LlmPrompt(ModelSettings.NONE, "", List.of(), null, List.of(byUrl)), event -> { }, () -> false)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Image from Url");
    }

    @Test
    void sendsNoSystemMessageWithoutInstructions() {
        AtomicReference<LlmChatGatewayRequest> asked = new AtomicReference<>();
        LlmChatGateway chat = (request, handler, cancellation, listener) -> asked.set(request);

        LlmChatModelGateway.of(chat, "mini")
                .ask(new ModelRequest(TurnId.of("r1"), SessionId.of("s1"), new LlmPrompt(ModelSettings.NONE, "", List.of(), null, List.of(TurnMessage.user(List.of(new ContentPart.Text("Hi"))))), event -> { }, () -> false));

        assertThat(asked.get().messages()).extracting(LlmMessage::role).containsExactly(MessageRole.USER);
    }

    @Test
    void answersWithTheStreamedTextAndReportsItAsItArrives() {
        LlmChatGateway chat = (request, handler, cancellation, listener) -> {
            handler.accept(new LlmChatStreamChunk.TextDelta("Twelve "));
            handler.accept(new LlmChatStreamChunk.TextDelta("o'clock."));
            handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 10, 3, 0, 0));
        };
        List<TurnStreamEvent> events = new ArrayList<>();

        LlmAnswer answer = LlmChatModelGateway.of(chat, "mini").ask(new ModelRequest(TurnId.of("r1"), SessionId.of("s1"), new LlmPrompt(ModelSettings.NONE, "", List.of(), null, List.of()), events::add, () -> false));

        assertThat(answer.messages()).extracting(TurnMessage::type, TurnMessage::text)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(TurnMessage.Type.ASSISTANT, "Twelve o'clock."));
        assertThat(answer.usage()).isEqualTo(Usage.of(10, 3));
        assertThat(answer.truncated()).isFalse();
        assertThat(events).containsExactly(
                new TurnStreamEvent.TextDelta("Twelve "), new TurnStreamEvent.TextDelta("o'clock."));
    }

    @Test
    void answersWithTheToolCallsTheModelAskedFor() {
        ai.mindconnect.llm.model.domain.ToolCall call = new ai.mindconnect.llm.model.domain.ToolCall("c1", "current_time", Map.of("zone", "Asia/Tokyo"));
        LlmChatGateway chat = (request, handler, cancellation, listener) -> {
            handler.accept(new LlmChatStreamChunk.Done(FinishReason.TOOL_CALLS, 5, 2, 0, 0));
            listener.onCall(new LlmCallEvent(Instant.now(), 1, "mini", "gpt", 5, 2, 0, 0, "tool_calls", "{}",
                    List.of(), new LlmCallEvent.ResponseSummary("", List.of(call)), null, null));
        };

        LlmAnswer answer = LlmChatModelGateway.of(chat, "mini").ask(new ModelRequest(TurnId.of("r1"), SessionId.of("s1"), new LlmPrompt(ModelSettings.NONE, "", List.of(CLOCK), null, List.of()), e -> { }, () -> false));

        assertThat(answer.messages()).hasSize(1);
        assertThat(answer.messages().get(0).type()).isEqualTo(TurnMessage.Type.TOOL_CALL);
        assertThat(answer.messages().get(0).toolCalls())
                .containsExactly(ToolCall.of("c1", "current_time", Map.of("zone", "Asia/Tokyo")));
    }

    @Test
    void anAnswerCutOffByTheTokenLimitIsTruncated() {
        LlmChatGateway chat = (request, handler, cancellation, listener) -> {
            handler.accept(new LlmChatStreamChunk.TextDelta("Once upon"));
            handler.accept(new LlmChatStreamChunk.Done(FinishReason.LENGTH, 4, 100, 0, 0));
        };

        LlmAnswer answer = LlmChatModelGateway.of(chat, "mini").ask(new ModelRequest(TurnId.of("r1"), SessionId.of("s1"), new LlmPrompt(ModelSettings.NONE, "", List.of(), null, List.of()), e -> { }, () -> false));

        assertThat(answer.truncated()).isTrue();
    }

    @Test
    void cancelAbortsTheCallInFlight() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch aborted = new CountDownLatch(1);
        LlmChatGateway chat = (request, handler, cancellation, listener) -> {
            cancellation.registerAbort(aborted::countDown);
            started.countDown();
            try {
                aborted.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        LlmChatModelGateway provider = LlmChatModelGateway.of(chat, "mini");

        CompletableFuture<LlmAnswer> answer = CompletableFuture.supplyAsync(
                () -> provider.ask(new ModelRequest(TurnId.of("r1"), SessionId.of("s1"), new LlmPrompt(ModelSettings.NONE, "", List.of(), null, List.of()), e -> { }, () -> false)));
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        provider.cancel(TurnId.of("r1"));

        assertThat(aborted.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(answer.get(5, TimeUnit.SECONDS).messages()).isEmpty();
    }

    @Test
    void cancelOfARequestNotInFlightDoesNothing() {
        LlmChatModelGateway.of((request, handler, cancellation, listener) -> { }, "mini").cancel(TurnId.of("r9"));
    }
}
