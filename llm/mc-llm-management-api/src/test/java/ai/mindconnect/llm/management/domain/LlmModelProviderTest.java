package ai.mindconnect.llm.management.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class LlmModelProviderTest {

    @Test
    void ofFindsOursByTheirId() {
        assertThat(LlmModelProvider.of("ANTHROPIC")).isSameAs(StandardLlmModelProvider.ANTHROPIC);
    }

    @Test
    void ofKeepsAProviderThatIsNoneOfOursByItsIdAlone() {
        LlmModelProvider own = LlmModelProvider.of("MY_CLOUD");

        assertThat(own).isEqualTo(new NamedLlmModelProvider("MY_CLOUD"));
        assertThat(own.label()).isEqualTo("MY_CLOUD");
        assertThat(own.defaultBaseUrl()).isNull();
        assertThat(own.defaultCapabilities()).isEmpty();
        assertThat(own.baseUrlOr("https://my.cloud")).isEqualTo("https://my.cloud");
    }

    @Test
    void theReasoningSummaryIsOfferedOnlyWhereTheResponsesApiIsSpoken() {
        assertThat(StandardLlmModelProvider.OPENAI_CHAT_COMPLETIONS.additionalParams())
                .extracting(AdditionalParamSpec::key)
                .contains("reasoning_effort").doesNotContain("reasoning_summary");
        assertThat(StandardLlmModelProvider.OPENAI.additionalParams())
                .extracting(AdditionalParamSpec::key)
                .contains("reasoning_effort", "reasoning_summary");
    }

    @Test
    void aTextToSpeechConfigGetsTheSpeechParametersAndATranscriptionOneItsOwn() {
        for (StandardLlmModelProvider provider : List.of(StandardLlmModelProvider.OPENAI, StandardLlmModelProvider.GROQ)) {
            assertThat(provider.additionalParams(LlmConfigType.TEXT_TO_SPEECH)).extracting(AdditionalParamSpec::key)
                    .containsExactly("voice", "instructions", "speed", "response_format");
            assertThat(provider.additionalParams(LlmConfigType.TEXT_TO_SPEECH).getLast().options()).contains("mp3")
                    .doesNotContain("json");
            assertThat(provider.additionalParams(LlmConfigType.SPEECH_TO_TEXT)).extracting(AdditionalParamSpec::key)
                    .containsExactly("language", "prompt", "stream", "response_format");
        }
        assertThat(StandardLlmModelProvider.ANTHROPIC.additionalParams(LlmConfigType.TEXT_TO_SPEECH)).isEmpty();
    }
}
