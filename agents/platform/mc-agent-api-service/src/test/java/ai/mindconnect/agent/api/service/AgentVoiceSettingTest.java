package ai.mindconnect.agent.api.service;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An agent's speech configs and greeting are read from and written into its {@code voice} map, beside
 * whatever else the map holds; a blank name or greeting is none, and a name that cannot be found is the
 * installation's default.
 */
class AgentVoiceSettingTest {

    private static final Function<String, Optional<LlmConfig>> ONLY_AGENT_STT = name -> "agent-stt".equals(name)
            ? Optional.of(LlmConfig.alias(name, "whisper")) : Optional.empty();

    @Test
    void both_names_are_read_from_the_voice_map() {
        AgentVoiceSetting read = AgentVoiceSetting.ofAgent(Map.of("voice",
                Map.of("speechToText", "agent-stt", "textToSpeech", "agent-tts", "answerQuestionByVoice", Map.of())));

        assertThat(read).isEqualTo(new AgentVoiceSetting("agent-stt", "agent-tts", null));
    }

    @Test
    void no_voice_map_a_blank_name_or_one_that_is_no_text_is_none() {
        assertThat(AgentVoiceSetting.ofAgent(Map.of())).isEqualTo(AgentVoiceSetting.of());
        assertThat(AgentVoiceSetting.ofAgent(null)).isEqualTo(AgentVoiceSetting.of());
        assertThat(AgentVoiceSetting.ofAgent(Map.of("voice", "loud"))).isEqualTo(AgentVoiceSetting.of());
        assertThat(AgentVoiceSetting.ofAgent(Map.of("voice", Map.of("speechToText", "  ", "textToSpeech", 3))))
                .isEqualTo(AgentVoiceSetting.of());
    }

    @Test
    void writing_keeps_the_other_entries_of_the_voice_map_and_of_the_metadata() {
        Map<String, Object> metadata = Map.of("group", "assistants",
                "voice", Map.of("phraseAfterSilence", Map.of("enabled", false), "speechToText", "old-stt"));

        Map<String, Object> written = new AgentVoiceSetting("agent-stt", "agent-tts", null).writeTo(metadata);

        assertThat(written).containsEntry("group", "assistants");
        assertThat(written.get("voice")).isEqualTo(Map.of("phraseAfterSilence", Map.of("enabled", false),
                "speechToText", "agent-stt", "textToSpeech", "agent-tts"));
    }

    @Test
    void a_name_that_is_none_is_taken_out_and_an_empty_voice_map_with_it() {
        Map<String, Object> metadata = Map.of("voice", Map.of("speechToText", "agent-stt", "textToSpeech", "agent-tts"));

        assertThat(new AgentVoiceSetting(" ", "agent-tts", null).writeTo(metadata).get("voice"))
                .isEqualTo(Map.of("textToSpeech", "agent-tts"));
        assertThat(AgentVoiceSetting.of().writeTo(metadata)).doesNotContainKey("voice");
        assertThat(AgentVoiceSetting.of().writeTo(Map.of("group", "g"))).isEqualTo(Map.of("group", "g"));
    }

    @Test
    void the_greeting_is_read_written_beside_the_other_entries_and_blank_is_none() {
        Map<String, Object> metadata = Map.of("voice", Map.of("textToSpeech", "agent-tts", "greeting", "  Hallo, hier ist Ida.  ",
                "phraseAfterSilence", Map.of("enabled", false)));

        AgentVoiceSetting read = AgentVoiceSetting.ofAgent(metadata);
        assertThat(read).isEqualTo(new AgentVoiceSetting(null, "agent-tts", "Hallo, hier ist Ida."));
        assertThat(read.withGreeting("Guten Tag.").writeTo(metadata).get("voice")).isEqualTo(Map.of(
                "textToSpeech", "agent-tts", "greeting", "Guten Tag.", "phraseAfterSilence", Map.of("enabled", false)));
        assertThat(read.withGreeting("   ").writeTo(metadata).get("voice")).isEqualTo(Map.of(
                "textToSpeech", "agent-tts", "phraseAfterSilence", Map.of("enabled", false)));
        assertThat(AgentVoiceSetting.ofAgent(Map.of("voice", Map.of("greeting", " "))).greeting()).isNull();
        assertThat(AgentVoiceSetting.ofAgent(Map.of("voice", Map.of("greeting", 7))).greeting()).isNull();
    }

    @Test
    void a_name_that_is_found_is_used_one_that_is_not_or_none_is_the_default() {
        assertThat(new AgentVoiceSetting("agent-stt", null, null).speechToTextOr("speech-to-text", "scout", ONLY_AGENT_STT))
                .isEqualTo("agent-stt");
        assertThat(new AgentVoiceSetting("deleted-stt", null, null).speechToTextOr("speech-to-text", "scout", ONLY_AGENT_STT))
                .isEqualTo("speech-to-text");
        assertThat(AgentVoiceSetting.of().textToSpeechOr("text-to-speech", "scout", ONLY_AGENT_STT))
                .isEqualTo("text-to-speech");
        assertThat(new AgentVoiceSetting(null, "broken", null).textToSpeechOr("text-to-speech", "scout", name -> {
            throw new IllegalStateException("Circular LLM alias chain");
        })).as("a broken alias is not found").isEqualTo("text-to-speech");
    }

    @Test
    void the_configs_of_a_type_are_those_of_that_type_and_the_aliases_that_lead_to_one() {
        LlmConfig whisper = LlmConfig.of("whisper", StandardLlmModelProvider.OPENAI, "whisper-1")
                .withType(LlmConfigType.SPEECH_TO_TEXT);
        LlmConfig tts = LlmConfig.of("tts", StandardLlmModelProvider.OPENAI, "gpt-4o-mini-tts")
                .withType(LlmConfigType.TEXT_TO_SPEECH);
        LlmConfig chat = LlmConfig.of("chat", StandardLlmModelProvider.OPENAI, "gpt-4o");
        LlmConfig sttAlias = LlmConfig.alias("speech-to-text", "whisper");
        LlmConfig broken = LlmConfig.alias("gone", "nowhere");
        List<LlmConfig> configs = List.of(chat, sttAlias, whisper, tts, broken);

        assertThat(AgentVoiceSetting.configsOfType(configs, LlmConfigType.SPEECH_TO_TEXT))
                .containsExactly(sttAlias, whisper);
        assertThat(AgentVoiceSetting.configsOfType(configs, LlmConfigType.TEXT_TO_SPEECH)).containsExactly(tts);
    }
}
