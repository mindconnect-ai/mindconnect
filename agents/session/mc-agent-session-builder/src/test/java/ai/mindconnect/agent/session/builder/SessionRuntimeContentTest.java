package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionRuntime;

/** A message with an image beside its text, in one call: the model is asked with both parts. */
@Timeout(30)
class SessionRuntimeContentTest {

    private static final byte[] PIXEL = {(byte) 0x89, 'P', 'N', 'G'};

    private final ScriptedModel model = new ScriptedModel();

    @TempDir
    Path directory;

    private SessionRuntime runtime() {
        return new SessionRuntimeBuilder().modelGateway(model).without(SessionTitleGeneratorPlugin.class).build();
    }

    @Test
    void ask_hands_the_model_the_text_and_the_image_of_the_message() throws Exception {
        Path chart = Files.write(directory.resolve("chart.png"), PIXEL);
        model.answer("A rising line.");

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().open(SessionSpec.of(AgentDefinition.builder()
                    .name("a")
                    .description("Looks")
                    .instructions("Look.")
                    .model("any")
                    .build()));

            String answer = runtime.turnService().run(new TurnRequest(session.id(),
                    List.of(new ContentPart.Text("What does the chart show?"), ContentPart.Image.of(chart)), Map.of()))
                    .answered().text();

            assertThat(answer).isEqualTo("A rising line.");
        }
        TurnMessage asked = model.requests().get(0).messages().stream()
                .filter(message -> message.type() == TurnMessage.Type.USER).reduce((first, second) -> second)
                .orElseThrow();
        assertThat(asked.content()).containsExactly(new ContentPart.Text("What does the chart show?"),
                new ContentPart.Image(new ContentPart.MediaSource.Inline(
                        Base64.getEncoder().encodeToString(PIXEL), "image/png"), ContentPart.Image.Detail.AUTO,
                        "chart.png"));
    }

    @Test
    void start_without_a_listener_takes_the_content_and_returns_the_ended_turn() throws Exception {
        Path report = Files.write(directory.resolve("report.pdf"), PIXEL);
        model.answer("Two pages.");

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().open(SessionSpec.of(AgentDefinition.builder()
                    .name("a")
                    .description("Reads")
                    .instructions("Read.")
                    .model("any")
                    .build()));

            Turn turn = runtime.turnService().run(new TurnRequest(session.id(),
                    List.of(ContentPart.text("How long is it?"), ContentPart.Document.of(report)), Map.of()));

            assertThat(turn.outcome()).hasValueSatisfying(outcome -> assertThat(outcome.text()).isEqualTo("Two pages."));
        }
        TurnMessage asked = model.requests().get(0).messages().stream()
                .filter(message -> message.type() == TurnMessage.Type.USER).reduce((first, second) -> second)
                .orElseThrow();
        assertThat(asked.content()).containsExactly(ContentPart.text("How long is it?"),
                ContentPart.Document.of(PIXEL, "application/pdf", "report.pdf"));
    }

    @Test
    void an_image_from_its_bytes_is_carried_inline_with_its_media_type() {
        assertThat(ContentPart.Image.of(PIXEL, "image/png").source()).isEqualTo(
                new ContentPart.MediaSource.Inline(Base64.getEncoder().encodeToString(PIXEL), "image/png"));
    }
}
