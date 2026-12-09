package ai.mindconnect.demo.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.domain.TurnRequest;

/**
 * What {@link ImageDemo} claims, with a model that keeps what it was asked: the picture it ships as a
 * resource reaches the model beside the question.
 */
@Timeout(30)
class ImageDemoTest {

    @Test
    void the_model_reads_the_image_beside_the_question() throws Exception {
        List<LlmPrompt> asked = new ArrayList<>();
        ModelGateway model = new ModelGateway() {
            @Override
            public synchronized LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                                              BooleanSupplier cancelRequested) {
                asked.add(prompt);
                return LlmAnswer.of(List.of(TurnMessage.assistant("A green triangle with 73 on it.")), Usage.ZERO);
            }

            @Override
            public void cancel(TurnId requestId) {
            }
        };

        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(model)
                .without(SessionTitleGeneratorPlugin.class)
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(AgentDefinition.builder()
                    .name("assistant")
                    .description("Looks.")
                    .instructions("You answer.")
                    .model("any")
                    .build()));

            byte[] png;
            try (InputStream resource = ImageDemo.class.getResourceAsStream("/triangle.png")) {
                png = resource.readAllBytes();
            }

            Turn turn = runtime.turnService().run(new TurnRequest(session.id(),
                    List.of(ContentPart.text(ImageDemo.QUESTION), ContentPart.Image.of(png, "image/png")), Map.of()));

            assertThat(turn.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(turn.outcome().orElseThrow().text()).isEqualTo("A green triangle with 73 on it.");
            TurnMessage question = asked.getFirst().history().getLast();
            assertThat(question.text()).isEqualTo(ImageDemo.QUESTION);
            assertThat(question.content()).hasAtLeastOneElementOfType(ContentPart.Image.class);
        }
    }
}
