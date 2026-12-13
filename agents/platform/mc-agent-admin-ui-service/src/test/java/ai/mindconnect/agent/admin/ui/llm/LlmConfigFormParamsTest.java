package ai.mindconnect.agent.admin.ui.llm;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** A config's provider parameters are saved for its own type: speech and transcription keep theirs apart. */
class LlmConfigFormParamsTest {

    private static Map<String, Object> form(LlmConfig config, Map<String, Object> params) {
        Map<String, Object> raw = new HashMap<>(params);
        raw.put("name", config.name());
        raw.put("provider", config.provider().id());
        raw.put("model", config.model());
        raw.put("type", config.type().name());
        return raw;
    }

    @Test
    void a_text_to_speech_config_saves_its_voice_and_format_and_no_transcription_value() {
        LlmConfig speech = LlmConfig.of("text-to-speech", StandardLlmModelProvider.OPENAI, "gpt-4o-mini-tts")
                .withType(LlmConfigType.TEXT_TO_SPEECH)
                .withAdditionalParams(Map.of("voice", "nova", "language", "de"));

        LlmConfig saved = LlmConfigFormReader.toConfig(speech, form(speech, Map.of(
                "voice", "onyx", "instructions", "", "speed", "1.2", "response_format", "wav")));

        assertThat(saved.additionalParams())
                .containsEntry("voice", "onyx")
                .containsEntry("speed", "1.2")
                .containsEntry("response_format", "wav")
                .doesNotContainKeys("instructions", "language");

        LlmConfig again = LlmConfigFormReader.toConfig(saved, form(saved, Map.of()));
        assertThat(again.additionalParams()).as("a form without the fields keeps them")
                .containsEntry("voice", "onyx").containsEntry("response_format", "wav");
    }

    @Test
    void a_speech_to_text_config_keeps_its_response_format_and_drops_a_voice() {
        LlmConfig transcription = LlmConfig.of("speech-to-text", StandardLlmModelProvider.OPENAI, "whisper-1")
                .withType(LlmConfigType.SPEECH_TO_TEXT)
                .withAdditionalParams(Map.of("voice", "nova", "response_format", "json"));

        LlmConfig saved = LlmConfigFormReader.toConfig(transcription, form(transcription, Map.of("language", "de")));

        assertThat(saved.additionalParams())
                .containsEntry("language", "de")
                .containsEntry("response_format", "json")
                .doesNotContainKey("voice");
    }
}
