package ai.mindconnect.agent.loop.adapter.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.port.out.MediaReader;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.llm.model.api.domain.LlmCallEvent;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;

class LlmChatGatewayModelGatewayTest {

    private static final LlmCallEvent REPORTED = new LlmCallEvent(Instant.EPOCH, 12, "config", "model", 10, 1,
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

        LlmAnswer answer = gateway.ask("t1", "s1", new LlmPrompt(ModelSettings.ofModel("model"),
                "You help.", List.of(), List.of(TurnMessage.user(List.of(new ContentPart.Text("Hi"))))), event -> { });

        assertThat(answer.message()).extracting(TurnMessage::text).containsExactly("Hello.");
        assertThat(heard).containsExactly("t1 {\"input\":\"Hi\"}");
    }
}
