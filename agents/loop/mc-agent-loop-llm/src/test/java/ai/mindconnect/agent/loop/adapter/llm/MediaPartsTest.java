package ai.mindconnect.agent.loop.adapter.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ContentPart.MediaSource;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.MediaReader;
import ai.mindconnect.llm.management.domain.LlmCapability;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.model.domain.LlmContent;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/** A stored file in a user's message: shown to a model that reads it, in the turn that brought it. */
class MediaPartsTest {

    private static final ContentPart.Image OWL = new ContentPart.Image(new MediaSource.FileId("f-1"),
            ContentPart.Image.Detail.AUTO, "owl.png");
    private static final SessionId SESSION = SessionId.of("s-1");
    private static final MediaReader STORE = (sessionId, file) -> "f-1".equals(file.fileId())
            ? Optional.of(new MediaSource.Inline("b3ds", "image/png")) : Optional.empty();

    private static LlmConfig model(Set<LlmCapability> capabilities) {
        return new LlmConfig(LlmConfigId.random(), "model", StandardLlmModelProvider.OPENAI, "some-model", "https://example",
                "key", 0.7, 4096, Map.of(), null, false, null, null, null, null, capabilities, List.of(), null);
    }

    private static TurnMessage inTurn(String turnId) {
        return TurnMessage.user(List.of(OWL)).inTurn(TurnId.of(turnId));
    }

    @Test
    void a_stored_image_of_the_turn_underway_goes_to_a_model_that_reads_images() {
        MediaParts parts = new MediaParts(STORE, SESSION, model(Set.of(LlmCapability.VISION)), TurnId.of("t2"), List.of());

        assertThat(parts.llmContent(OWL, inTurn("t2"))).isEqualTo(new LlmContent.Image("b3ds", "image/png"));
    }

    @Test
    void a_note_stands_in_for_what_the_model_is_not_shown() {
        MediaParts reads = new MediaParts(STORE, SESSION, model(Set.of(LlmCapability.VISION)), TurnId.of("t2"), List.of());

        assertThat(text(reads.llmContent(OWL, inTurn("t1")))).as("an earlier turn's")
                .isEqualTo("[System note — image attached: owl.png — sent in an earlier turn, not resent.]");
        assertThat(text(new MediaParts(STORE, SESSION, model(Set.of()), TurnId.of("t2"), List.of()).llmContent(OWL, inTurn("t2"))))
                .contains("this model does not read images");
        assertThat(text(new MediaParts(STORE, SESSION, null, TurnId.of("t2"), List.of()).llmContent(OWL, inTurn("t2"))))
                .as("a model nothing is known of").contains("does not read images");
        assertThat(text(new MediaParts(MediaReader.none(), SESSION, model(Set.of(LlmCapability.VISION)), TurnId.of("t2"), List.of())
                .llmContent(OWL, inTurn("t2")))).contains("no longer available");
    }

    private static String text(LlmContent content) {
        return ((LlmContent.Text) content).text();
    }
}
