package ai.mindconnect.agent.loop.adapter.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.port.out.MediaReader;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.port.out.ModelRequest;
import ai.mindconnect.llm.model.domain.LlmCallEvent;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.model.domain.MessageRole;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.domain.LlmProviderException;
import ai.mindconnect.llm.model.domain.LlmTransientException;
import ai.mindconnect.llm.gateway.domain.UnknownLlmConfigException;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;

class LlmChatGatewayModelGatewayTest {

    private static final LlmCallEvent REPORTED = new LlmCallEvent(Instant.EPOCH, 12, "config", "model", 10, 1, 0, 0,
            "stop", "{\"input\":\"Hi\"}", List.of("event: done"), null, null, null);

    @Test
    void what_the_gateway_reports_about_a_provider_call_is_heard_with_the_turn_it_was_made_for() {
        LlmChatGateway chat = (request, handler, cancellation, listener) -> {
            handler.accept(new LlmChatStreamChunk.TextDelta("Hello."));
            listener.onCall(REPORTED);
        };
        List<String> heard = new ArrayList<>();
        LlmChatModelGateway gateway = new LlmChatModelGateway(chat, null,
                (requestId, event) -> heard.add(requestId + " " + event.requestJson()),
                model -> java.util.Optional.empty(), MediaReader.none());

        LlmAnswer answer = gateway.ask(new ModelRequest(TurnId.of("t1"), SessionId.of("s1"), new LlmPrompt(ModelSettings.of("model"),
                "You help.", List.of(), null, List.of(TurnMessage.user(List.of(new ContentPart.Text("Hi"))))), event -> { }, () -> false));

        assertThat(answer.messages()).extracting(TurnMessage::text).containsExactly("Hello.");
        assertThat(heard).containsExactly("t1 {\"input\":\"Hi\"}");
    }

    @Test
    void the_answer_names_the_config_and_model_of_the_call_that_gave_it_not_of_one_that_failed() {
        LlmCallEvent refused = new LlmCallEvent(Instant.EPOCH, 3, "primary", "big-model", 0, 0, 0, 0, null, "{}",
                List.of(), null, 429, "rate limited");
        LlmCallEvent answered = new LlmCallEvent(Instant.EPOCH, 12, "fallback", "small-model", 10, 1, 0, 0, "stop", "{}",
                List.of(), null, null, null);
        LlmChatModelGateway gateway = LlmChatModelGateway.of((request, handler, cancellation, listener) -> {
            listener.onCall(refused);
            handler.accept(new LlmChatStreamChunk.TextDelta("Hello."));
            listener.onCall(answered);
        }, null);

        TurnMessage message = ask(gateway).messages().getFirst();

        assertThat(message.llmConfigName()).contains("fallback");
        assertThat(message.modelName()).contains("small-model");
    }

    @Test
    void a_call_told_to_stop_answers_what_it_had_as_cut_off() {
        java.util.concurrent.atomic.AtomicReference<LlmChatModelGateway> self = new java.util.concurrent.atomic.AtomicReference<>();
        self.set(LlmChatModelGateway.of((request, handler, cancellation, listener) -> {
            handler.accept(new LlmChatStreamChunk.TextDelta("Half a summ"));
            self.get().cancel(TurnId.of("t1"));
        }, null));

        LlmAnswer answer = ask(self.get());

        assertThat(answer.messages()).extracting(TurnMessage::text).containsExactly("Half a summ");
        assertThat(answer.truncated()).isTrue();
    }

    @Test
    void a_call_of_a_turn_told_to_stop_before_it_came_in_never_reaches_the_model() {
        List<String> asked = new ArrayList<>();
        LlmChatModelGateway gateway = LlmChatModelGateway.of((request, handler, cancellation, listener) -> {
            asked.add("asked");
            handler.accept(new LlmChatStreamChunk.TextDelta("Never said."));
        }, null);
        List<Object> heard = new ArrayList<>();

        LlmAnswer answer = gateway.ask(new ModelRequest(TurnId.of("t1"), SessionId.of("s1"), prompt(), heard::add, () -> true));

        assertThat(asked).isEmpty();
        assertThat(heard).isEmpty();
        assertThat(answer.messages()).isEmpty();
        assertThat(answer.truncated()).isTrue();
    }

    @Test
    void a_stop_that_arrives_as_the_cancel_state_is_read_finds_the_call_in_flight_and_aborts_it() {
        AtomicReference<LlmChatModelGateway> self = new AtomicReference<>();
        List<Boolean> cancelledAsTheModelIsAsked = new ArrayList<>();
        self.set(LlmChatModelGateway.of((request, handler, cancellation, listener) ->
                cancelledAsTheModelIsAsked.add(cancellation.isCancelled()), null));

        // The state still reads "go on", and the stop comes right behind that read.
        LlmAnswer answer = self.get().ask(new ModelRequest(TurnId.of("t1"), SessionId.of("s1"), prompt(), event -> { }, () -> {
            self.get().cancel(TurnId.of("t1"));
            return false;
        }));

        assertThat(cancelledAsTheModelIsAsked).containsExactly(true);
        assertThat(answer.truncated()).isTrue();
    }

    @Test
    void a_failure_the_gateway_can_tell_is_thrown_with_its_kind_and_the_message_it_always_had() {
        assertThat(failureOf(new LlmTransientException(429, 0, "OpenAI rate limit (HTTP 429)")))
                .isEqualTo(new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "OpenAI rate limit (HTTP 429)"));
        assertThat(failureOf(new LlmTransientException(529, 0, "Anthropic overloaded (HTTP 529)")))
                .isEqualTo(new TurnFailure(TurnFailure.Kind.MODEL_UNAVAILABLE, "Anthropic overloaded (HTTP 529)"));
        assertThat(failureOf(new UnknownLlmConfigException("gpt-9")))
                .isEqualTo(new TurnFailure(TurnFailure.Kind.MODEL_NOT_CONFIGURED, "LlmConfig not found: gpt-9"));
    }

    @Test
    void an_error_the_provider_answered_is_a_failure_of_no_particular_kind_not_a_fault() {
        assertThat(failureOf(new LlmProviderException(401, "OpenAI stream error: 401")))
                .isEqualTo(new TurnFailure(TurnFailure.Kind.OTHER, "OpenAI stream error: 401"));
    }

    @Test
    void any_other_failure_is_thrown_as_it_was() {
        RuntimeException thrown = new IllegalStateException("a fault of the runtime");
        LlmChatModelGateway gateway = LlmChatModelGateway.of((request, handler, cancellation, listener) -> {
            throw thrown;
        }, null);

        assertThatThrownBy(() -> ask(gateway)).isSameAs(thrown);
    }

    private static TurnFailure failureOf(RuntimeException thrown) {
        LlmChatModelGateway gateway = LlmChatModelGateway.of((request, handler, cancellation, listener) -> {
            throw thrown;
        }, null);
        TurnFailedException failed = catchThrowableOfType(TurnFailedException.class, () -> ask(gateway));
        assertThat(failed.getCause()).isSameAs(thrown);
        assertThat(failed.getMessage()).isEqualTo(thrown.getMessage());
        return failed.failure();
    }

    @Test
    void the_model_is_sent_every_call_directly_followed_by_its_result_whatever_the_history_holds() {
        List<LlmMessage> sent = new ArrayList<>();
        LlmChatModelGateway gateway = LlmChatModelGateway.of((request, handler, cancellation, listener) -> {
            sent.addAll(request.messages());
            handler.accept(new LlmChatStreamChunk.TextDelta("Hello."));
        }, null);
        List<TurnMessage> history = List.of(
                TurnMessage.user(List.of(new ContentPart.Text("Look it up"))),
                TurnMessage.toolCalls(List.of(ToolCall.of("lost", "search", Map.of()))),
                TurnMessage.user(List.of(new ContentPart.Text("Hi"))),
                TurnMessage.toolResult("cut-off", "search", "from a summarised part", false));

        gateway.ask(new ModelRequest(TurnId.of("t1"), SessionId.of("s1"), new LlmPrompt(ModelSettings.of("model"), "",
                List.of(), null, history), event -> { }, () -> false));

        assertThat(sent).extracting(LlmMessage::role).containsExactly(MessageRole.USER, MessageRole.ASSISTANT,
                MessageRole.TOOL, MessageRole.USER);
        assertThat(sent.get(2).toolCallId()).isEqualTo("lost");
    }

    @Test
    void what_the_model_says_before_its_tool_calls_stays_on_the_message_and_is_sent_back_with_the_calls() {
        LlmChatModelGateway gateway = LlmChatModelGateway.of((request, handler, cancellation, listener) -> {
            handler.accept(new LlmChatStreamChunk.TextDelta("Let me look "));
            handler.accept(new LlmChatStreamChunk.TextDelta("that up."));
            handler.accept(new LlmChatStreamChunk.ToolCallDelta(0, "c1", "web_search", "{}"));
        }, null);

        TurnMessage message = ask(gateway).messages().getFirst();

        assertThat(message.type()).isEqualTo(TurnMessage.Type.TOOL_CALL);
        assertThat(message.text()).isEqualTo("Let me look that up.");
        assertThat(message.toolCalls()).extracting(ToolCall::toolName).containsExactly("web_search");

        List<LlmMessage> sent = new ArrayList<>();
        LlmChatModelGateway next = LlmChatModelGateway.of((request, handler, cancellation, listener) -> {
            sent.addAll(request.messages());
            handler.accept(new LlmChatStreamChunk.TextDelta("Sunny."));
        }, null);
        next.ask(new ModelRequest(TurnId.of("t1"), SessionId.of("s1"), new LlmPrompt(ModelSettings.of("model"), "", List.of(), null,
                List.of(TurnMessage.user("Weather?"), message, TurnMessage.toolResult("c1", "web_search", "sunny", false))),
                event -> { }, () -> false));

        assertThat(sent.get(1).role()).isEqualTo(MessageRole.ASSISTANT);
        assertThat(sent.get(1).content()).isEqualTo("Let me look that up.");
        assertThat(sent.get(1).toolCalls()).singleElement().satisfies(call -> assertThat(call.name()).isEqualTo("web_search"));
    }

    @Test
    void a_message_that_only_calls_tools_is_sent_without_text() {
        List<LlmMessage> sent = new ArrayList<>();
        LlmChatModelGateway gateway = LlmChatModelGateway.of((request, handler, cancellation, listener) -> {
            sent.addAll(request.messages());
            handler.accept(new LlmChatStreamChunk.TextDelta("Done."));
        }, null);

        gateway.ask(new ModelRequest(TurnId.of("t1"), SessionId.of("s1"), new LlmPrompt(ModelSettings.of("model"), "", List.of(), null,
                List.of(TurnMessage.user("Go"), TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))),
                        TurnMessage.toolResult("c1", "bash", "ok", false))), event -> { }, () -> false));

        assertThat(sent.get(1).content()).isNull();
    }

    private static LlmAnswer ask(LlmChatModelGateway gateway) {
        return gateway.ask(new ModelRequest(TurnId.of("t1"), SessionId.of("s1"), prompt(), event -> { }, () -> false));
    }

    private static LlmPrompt prompt() {
        return new LlmPrompt(ModelSettings.of("model"),
                "You help.", List.of(), null, List.of(TurnMessage.user(List.of(new ContentPart.Text("Hi")))));
    }
}
