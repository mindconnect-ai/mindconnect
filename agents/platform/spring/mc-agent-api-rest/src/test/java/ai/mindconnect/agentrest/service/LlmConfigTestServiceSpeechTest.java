package ai.mindconnect.agentrest.service;

import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** The Test button of a text-to-speech config: audio when it works, a readable error when not. */
class LlmConfigTestServiceSpeechTest {

    private static final LlmConfig TTS = LlmConfig.of("text-to-speech", StandardLlmModelProvider.OPENAI,
            "gpt-4o-mini-tts").withType(LlmConfigType.TEXT_TO_SPEECH).withApiKey("key");

    @Test
    void speaks_the_text_by_the_configs_name_and_hands_the_audio_back() {
        AtomicReference<String> named = new AtomicReference<>();
        var service = service(request -> {
            named.set(request.configName());
            return new LlmSpeechResult(new byte[2048], "audio/mpeg");
        });

        var test = service.testSpeech(TTS, "Hallo");

        assertThat(named.get()).isEqualTo("text-to-speech");
        assertThat(test.result().ok()).isTrue();
        assertThat(test.audio()).hasSize(2048);
        assertThat(test.contentType()).isEqualTo("audio/mpeg");
        assertThat(test.result().finishReason()).isEqualTo("audio/mpeg · 2 KB");
    }

    @Test
    void a_provider_failure_is_reported_not_thrown() {
        var service = service(request -> {
            throw new IllegalStateException("Speech call failed (401): invalid key");
        });

        var test = service.testSpeech(TTS, "Hallo");

        assertThat(test.result().ok()).isFalse();
        assertThat(test.result().errorMessage()).contains("401");
        assertThat(test.audio()).isNull();
    }

    @Test
    void without_a_speech_gateway_it_says_so() {
        var test = service(null).testSpeech(TTS, "Hallo");

        assertThat(test.result().errorMessage()).contains("No speech gateway");
    }

    private static LlmConfigTestService service(LlmSpeechGateway speech) {
        var beans = new StaticListableBeanFactory();
        if (speech != null) beans.addBean("speech", speech);
        return new LlmConfigTestService(null, beans.getBeanProvider(LlmEmbeddingGateway.class),
                beans.getBeanProvider(LlmTranscriptionGateway.class), beans.getBeanProvider(LlmSpeechGateway.class),
                beans.getBeanProvider(ai.mindconnect.plugin.PluginRegistry.class));
    }
}
