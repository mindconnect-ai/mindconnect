package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.model.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmTranscriptionModelRequest;
import ai.mindconnect.llm.gateway.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.gateway.domain.LlmTranscriptionGatewayRequest;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The one place where a config's defaults and a request's overrides meet. */
class LlmModelRequestMapperTest {

    private static LlmConfig claude(Map<String, Object> additionalParams) {
        return new LlmConfig(LlmConfigId.random(), "claude", StandardLlmModelProvider.ANTHROPIC, "claude-opus-4-8",
                null, "sk-secret", 0.7, 8192, additionalParams, 200_000, false, null, null, null, null, null, List.of(), null);
    }

    @Test
    void a_request_without_overrides_gets_the_configs_defaults() {
        LlmChatModelRequest request = LlmModelRequestMapper.chatRequest(claude(Map.of("thinking", "adaptive")),
                LlmChatGatewayRequest.of("claude", List.of(LlmMessage.user("hi"))));

        assertThat(request.model()).isEqualTo("claude-opus-4-8");
        assertThat(request.temperature()).isEqualTo(0.7);
        assertThat(request.maxOutputTokens()).isEqualTo(8192);
        assertThat(request.additionalParams().text("thinking")).isEqualTo("adaptive");
    }

    @Test
    void the_requests_overrides_win_over_the_configs_values() {
        LlmChatGatewayRequest gatewayRequest = new LlmChatGatewayRequest("claude", List.of(LlmMessage.user("hi")),
                List.of(), null, 0.2, 512, Map.of("effort", "low"));

        LlmChatModelRequest request = LlmModelRequestMapper.chatRequest(
                claude(Map.of("thinking", "adaptive", "effort", "high")), gatewayRequest);

        assertThat(request.temperature()).isEqualTo(0.2);
        assertThat(request.maxOutputTokens()).isEqualTo(512);
        assertThat(request.additionalParams().text("effort")).isEqualTo("low");
        assertThat(request.additionalParams().text("thinking")).isEqualTo("adaptive");
    }

    @Test
    void a_config_without_a_base_url_reaches_its_providers_default() {
        LlmModelEndpoint endpoint = LlmModelRequestMapper.endpoint(claude(Map.of()));

        assertThat(endpoint.baseUrl()).isEqualTo("https://api.anthropic.com");
        assertThat(endpoint.apiKey()).isEqualTo("sk-secret");
    }

    @Test
    void the_endpoint_never_shows_its_key() {
        assertThat(LlmModelRequestMapper.endpoint(claude(Map.of())).toString())
                .contains("https://api.anthropic.com")
                .doesNotContain("sk-secret");
    }

    @Test
    void a_transcription_takes_the_requests_language_over_the_configs_and_keeps_the_configs_prompt() {
        LlmConfig whisper = new LlmConfig(LlmConfigId.random(), "whisper", StandardLlmModelProvider.OPENAI,
                "whisper-1", null, "key", 0.0, 0,
                Map.of("language", "en", "prompt", "Mindconnect", "temperature", "0.2"),
                null, false, null, null, null, LlmConfigType.SPEECH_TO_TEXT, null, List.of(), null);
        LlmTranscriptionGatewayRequest recording = LlmTranscriptionGatewayRequest.of(
                "audio".getBytes(StandardCharsets.UTF_8), "speech.webm", "audio/webm").withLanguage("de");

        LlmTranscriptionModelRequest request = LlmModelRequestMapper.transcriptionRequest(whisper, recording);

        assertThat(request.model()).isEqualTo("whisper-1");
        assertThat(request.language()).isEqualTo("de");
        assertThat(request.prompt()).isEqualTo("Mindconnect");
        assertThat(request.additionalParams().text("temperature")).isEqualTo("0.2");
    }

    @Test
    void a_transcription_without_a_language_anywhere_leaves_it_absent() {
        LlmConfig whisper = LlmConfig.builder()
                .name("whisper")
                .provider(StandardLlmModelProvider.OPENAI)
                .model("whisper-1")
                .baseUrl("https://api.openai.com")
                .apiKey("key")
                .type(LlmConfigType.SPEECH_TO_TEXT)
                .build();

        LlmTranscriptionModelRequest request = LlmModelRequestMapper.transcriptionRequest(whisper,
                LlmTranscriptionGatewayRequest.of("audio".getBytes(StandardCharsets.UTF_8), "speech.webm", null));

        assertThat(request.language()).isNull();
        assertThat(request.prompt()).isNull();
    }
}
