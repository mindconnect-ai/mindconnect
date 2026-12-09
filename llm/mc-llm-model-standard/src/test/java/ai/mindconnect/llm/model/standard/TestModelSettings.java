package ai.mindconnect.llm.model.standard;

import ai.mindconnect.llm.model.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmParameterMap;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.model.domain.ToolChoice;
import ai.mindconnect.llm.model.domain.ToolDefinition;

import java.util.List;
import java.util.Map;

/**
 * What the tests of this module send a model: one model at one endpoint with the
 * values a gateway would have resolved, from which each test builds its requests.
 */
public record TestModelSettings(LlmModelEndpoint endpoint, String model, double temperature, int maxOutputTokens,
                                Map<String, Object> additionalParams) {

    public static TestModelSettings of(String baseUrl, String model, double temperature, int maxOutputTokens,
                                       Map<String, Object> additionalParams) {
        return new TestModelSettings(new LlmModelEndpoint(baseUrl, "sk-test"), model, temperature, maxOutputTokens,
                additionalParams);
    }

    public LlmChatModelRequest request(List<LlmMessage> messages) {
        return request(messages, List.of());
    }

    public LlmChatModelRequest request(List<LlmMessage> messages, List<ToolDefinition> tools) {
        return request(messages, tools, ToolChoice.AUTO);
    }

    public LlmChatModelRequest request(List<LlmMessage> messages, List<ToolDefinition> tools, ToolChoice toolChoice) {
        return new LlmChatModelRequest(model, messages, tools, toolChoice, temperature, maxOutputTokens,
                new LlmParameterMap(additionalParams));
    }
}
