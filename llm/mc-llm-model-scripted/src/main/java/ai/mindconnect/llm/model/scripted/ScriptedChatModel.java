package ai.mindconnect.llm.model.scripted;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.llm.model.scripted.ModelScript.Step;
import ai.mindconnect.llm.model.domain.Cancellation;
import ai.mindconnect.llm.model.domain.FinishReason;
import ai.mindconnect.llm.model.domain.LlmCallEvent;
import ai.mindconnect.llm.model.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmProviderException;
import ai.mindconnect.llm.model.domain.MessageRole;
import ai.mindconnect.llm.model.domain.ToolCall;
import ai.mindconnect.llm.model.domain.ToolChoice;
import ai.mindconnect.llm.model.port.out.LlmCallListener;
import ai.mindconnect.llm.model.port.out.LlmChatModel;

/**
 * A chat model that answers from the conversation it is sent instead of a provider: the latest user
 * message is the {@link ModelScript}, and the round of the turn is the number of assistant messages
 * after it, so the model keeps no state — a turn resumed after an approval, a restart or a reload goes
 * on with the step it stood at. A sub-agent gets its own script as the task its caller passes it.
 *
 * <p>A message that is no script is answered with a line that quotes it; a round whose step calls a
 * tool when the request offers none — the closing call at the round cap — answers instead. Held and
 * streamed steps listen to the cancellation, as a provider's connection would be closed.
 */
public final class ScriptedChatModel implements LlmChatModel {

    private final ObjectMapper objectMapper;

    public ScriptedChatModel(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void chatStreaming(LlmModelEndpoint endpoint, LlmChatModelRequest request,
                              Consumer<LlmChatStreamChunk> handler, Cancellation cancellation,
                              LlmCallListener listener) {
        Instant startedAt = Instant.now();
        Reply reply = new Reply(request, startedAt);
        try {
            Step step = stepFor(request);
            if (step.holdMillis() > 0 && waitCancelled(step.holdMillis(), cancellation)) {
                return;
            }
            switch (step.kind()) {
                case FAIL -> {
                    reply.failed(step.status(), step.text());
                    throw new LlmProviderException(step.status(), step.text());
                }
                case CALL, LOOP -> call(step, handler, reply);
                case ANSWER -> answer(step, request, handler, cancellation, reply);
            }
        } finally {
            listener.onCall(reply.event());
        }
    }

    private Step stepFor(LlmChatModelRequest request) {
        List<LlmMessage> messages = request.messages();
        int lastUser = lastIndexOf(messages, MessageRole.USER);
        String said = lastUser < 0 ? "" : messages.get(lastUser).contentOrEmpty();
        Step step;
        try {
            int round = (int) messages.subList(lastUser + 1, messages.size()).stream()
                    .filter(message -> message.role() == MessageRole.ASSISTANT).count();
            step = ModelScript.parse(said).map(script -> script.stepAt(round))
                    .orElseGet(() -> Step.answer("Scripted reply to: " + firstLine(said)));
        } catch (IllegalArgumentException e) {
            step = Step.answer("Script error: " + e.getMessage());
        }
        boolean toolsOffered = !request.tools().isEmpty() && request.toolChoice().type() != ToolChoice.Type.NONE;
        return step.callsTools() && !toolsOffered ? Step.answer("Answered without tools.") : step;
    }

    private void call(Step step, Consumer<LlmChatStreamChunk> handler, Reply reply) {
        List<ToolCall> calls = new ArrayList<>();
        for (int index = 0; index < step.calls().size(); index++) {
            ModelScript.Call call = step.calls().get(index);
            String id = "call_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            Map<String, Object> arguments = arguments(call);
            handler.accept(new LlmChatStreamChunk.ToolCallDelta(index, id, call.tool(), call.argumentsJson()));
            calls.add(new ToolCall(id, call.tool(), arguments));
        }
        handler.accept(new LlmChatStreamChunk.Done(FinishReason.TOOL_CALLS, reply.inputTokens(), 1, 0, 0));
        reply.called(calls);
    }

    private void answer(Step step, LlmChatModelRequest request, Consumer<LlmChatStreamChunk> handler,
                        Cancellation cancellation, Reply reply) {
        String text = step.text().replace("{results}", lastResults(request.messages()))
                .replace("{roles}", roles(request.messages()));
        for (String chunk : chunks(text, step.chunks())) {
            if (step.pauseMillis() > 0 && waitCancelled(step.pauseMillis(), cancellation)) {
                return;
            }
            handler.accept(new LlmChatStreamChunk.TextDelta(chunk));
            reply.said(chunk);
        }
        handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, reply.inputTokens(), text.length() / 4 + 1,
                0, 0));
        reply.answered();
    }

    private Map<String, Object> arguments(ModelScript.Call call) {
        try {
            return objectMapper.readValue(call.argumentsJson(), new TypeReference<Map<String, Object>>() { });
        } catch (JsonProcessingException e) {
            throw new LlmProviderException(0, "The script's arguments for " + call.tool() + " are no JSON object: "
                    + call.argumentsJson());
        }
    }

    /** The results of the tool calls of the round before, in the order they came. */
    private static String lastResults(List<LlmMessage> messages) {
        int lastAssistant = lastIndexOf(messages, MessageRole.ASSISTANT);
        return messages.subList(lastAssistant + 1, messages.size()).stream()
                .filter(message -> message.role() == MessageRole.TOOL)
                .map(LlmMessage::contentOrEmpty)
                .collect(Collectors.joining(" | "));
    }

    /** Who said each message the model was sent, the instructions left out: {@code user,assistant,tool}. */
    private static String roles(List<LlmMessage> messages) {
        return messages.stream().filter(message -> message.role() != MessageRole.SYSTEM)
                .map(message -> message.role().name().toLowerCase(Locale.ROOT))
                .collect(Collectors.joining(","));
    }

    /** Word by word when {@code count} says nothing, else in {@code count} pieces of about the same length. */
    private static List<String> chunks(String text, int count) {
        if (text.isEmpty()) {
            return List.of();
        }
        if (count <= 0) {
            return Arrays.asList(text.split("(?<= )"));
        }
        List<String> chunks = new ArrayList<>();
        int size = Math.max(1, (int) Math.ceil(text.length() / (double) count));
        for (int start = 0; start < text.length(); start += size) {
            chunks.add(text.substring(start, Math.min(text.length(), start + size)));
        }
        return chunks;
    }

    /** Waits, or stops waiting once the call is cancelled; whether it was. */
    private static boolean waitCancelled(long millis, Cancellation cancellation) {
        CountDownLatch cancelled = new CountDownLatch(1);
        Cancellation.Registration registration = cancellation.registerAbort(cancelled::countDown);
        try {
            return cancelled.await(millis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return true;
        } finally {
            registration.unregister();
        }
    }

    private static int lastIndexOf(List<LlmMessage> messages, MessageRole role) {
        for (int index = messages.size() - 1; index >= 0; index--) {
            if (messages.get(index).role() == role) {
                return index;
            }
        }
        return -1;
    }

    private static String firstLine(String text) {
        String line = text.strip().lines().findFirst().orElse("");
        return line.length() > 80 ? line.substring(0, 80) : line;
    }

    /** What the call said so far, reported once it ends as a provider's call is. */
    private static final class Reply {
        private final LlmChatModelRequest request;
        private final Instant startedAt;
        private final StringBuilder text = new StringBuilder();
        private List<ToolCall> calls = List.of();
        private String finishReason;
        private Integer errorStatus;
        private String errorBody;

        Reply(LlmChatModelRequest request, Instant startedAt) {
            this.request = request;
            this.startedAt = startedAt;
        }

        int inputTokens() {
            return request.messages().size() * 10;
        }

        void said(String chunk) {
            text.append(chunk);
        }

        void answered() {
            finishReason = FinishReason.STOP.name();
        }

        void called(List<ToolCall> toolCalls) {
            calls = List.copyOf(toolCalls);
            finishReason = FinishReason.TOOL_CALLS.name();
        }

        void failed(int status, String body) {
            errorStatus = status;
            errorBody = body;
        }

        LlmCallEvent event() {
            boolean any = !text.isEmpty() || !calls.isEmpty();
            return new LlmCallEvent(startedAt, Instant.now().toEpochMilli() - startedAt.toEpochMilli(), null,
                    request.model(), finishReason == null ? 0 : inputTokens(), finishReason == null ? 0 : 1, 0, 0,
                    finishReason, "{\"scripted\":true}", List.of(),
                    any ? new LlmCallEvent.ResponseSummary(text.isEmpty() ? null : text.toString(), calls) : null,
                    errorStatus, errorBody);
        }
    }
}
