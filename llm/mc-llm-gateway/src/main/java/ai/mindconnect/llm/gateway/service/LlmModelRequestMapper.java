package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.model.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.domain.LlmParameterMap;
import ai.mindconnect.llm.model.domain.LlmSpeechModelRequest;
import ai.mindconnect.llm.model.domain.LlmTranscriptionModelRequest;
import ai.mindconnect.llm.gateway.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.gateway.domain.LlmSpeechGatewayRequest;
import ai.mindconnect.llm.gateway.domain.LlmTranscriptionGatewayRequest;

import java.util.HashMap;
import java.util.Map;

/**
 * Turns a resolved config and what a caller asked into what a model receives: the
 * one place where the config's defaults and the request's overrides are merged. The
 * gateways call it for every attempt, and so does whoever drives a model with a
 * config in hand and no gateway, so that no model ever merges or sees a config.
 * The config must be resolved: aliases followed, secrets in plain text.
 */
public final class LlmModelRequestMapper {

    private LlmModelRequestMapper() {
    }

    /** Where the config's model lives, the provider's default filled in when the config names no base URL. */
    public static LlmModelEndpoint endpoint(LlmConfig config) {
        String baseUrl = config.provider() == null ? config.baseUrl() : config.provider().baseUrlOr(config.baseUrl());
        return new LlmModelEndpoint(baseUrl, config.apiKey());
    }

    /**
     * The model of the config's provider, out of a bundle's models of one kind.
     *
     * @throws IllegalStateException if none serves the provider
     */
    static <M> M modelOf(Map<LlmModelProviderId, M> models, LlmConfig config, String kind) {
        M model = config.provider() == null ? null : models.get(new LlmModelProviderId(config.provider().id()));
        if (model == null) {
            throw new IllegalStateException("No " + kind + " model serves provider " + config.provider()
                    + " of LLM config '" + config.name() + "'");
        }
        return model;
    }

    /** The chat request with the request's temperature, output limit and parameters laid over the config's. */
    public static LlmChatModelRequest chatRequest(LlmConfig config, LlmChatGatewayRequest request) {
        return new LlmChatModelRequest(config.model(), request.messages(), request.tools(), request.toolChoice(),
                request.temperature() != null ? request.temperature() : config.defaultTemperature(),
                request.maxOutputTokens() != null ? request.maxOutputTokens() : config.maxOutputTokens(),
                merged(config.additionalParams(), request.additionalParams()));
    }

    /** The transcription request; the request's language and prompt win over the config's parameters of that name. */
    public static LlmTranscriptionModelRequest transcriptionRequest(LlmConfig config,
                                                                    LlmTranscriptionGatewayRequest request) {
        LlmParameterMap params = new LlmParameterMap(config.additionalParams());
        return new LlmTranscriptionModelRequest(config.model(), request.audio(), request.filename(),
                request.contentType(),
                firstNonBlank(request.language(), params.text("language")),
                firstNonBlank(request.prompt(), params.text("prompt")),
                params);
    }

    /** The speech request; the request's voice and format win over the config's {@code voice} and {@code response_format}. */
    public static LlmSpeechModelRequest speechRequest(LlmConfig config, LlmSpeechGatewayRequest request) {
        LlmParameterMap params = new LlmParameterMap(config.additionalParams());
        return new LlmSpeechModelRequest(config.model(), request.text(),
                firstNonBlank(request.voice(), params.text("voice")),
                firstNonBlank(request.format(), params.text("response_format")),
                params);
    }

    private static LlmParameterMap merged(Map<String, Object> configured, Map<String, Object> requested) {
        Map<String, Object> merged = new HashMap<>(configured);
        merged.putAll(requested);
        return new LlmParameterMap(merged);
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) return first;
        return second != null && !second.isBlank() ? second : null;
    }
}
