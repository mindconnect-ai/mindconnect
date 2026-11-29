package ai.mindconnect.llm.model.standard.openai;

import ai.mindconnect.llm.model.api.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.standard.StandardLlmModelProviderId;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;

/**
 * Azure OpenAI adapter.
 * <p>
 * URL shape: {@code {baseUrl}/openai/deployments/{model}/chat/completions?api-version=2024-02-01}
 * where {@code baseUrl} is {@code https://{resource}.openai.azure.com} and
 * {@code model} is the deployment name.
 * Auth uses the {@code api-key} header rather than {@code Authorization: Bearer}.
 */
public class AzureOpenAiChatModel extends AbstractOpenAiChatModel {

    private static final String API_VERSION = "2024-02-01";

    public AzureOpenAiChatModel(OkHttpClient httpClient, ObjectMapper objectMapper) {
        super(httpClient, objectMapper, StandardLlmModelProviderId.AZURE_OPENAI.id());
    }

    @Override
    protected String endpointUrl(LlmModelEndpoint endpoint, String model) {
        return endpoint.baseUrl()
                + "/openai/deployments/" + model
                + "/chat/completions?api-version=" + API_VERSION;
    }

    @Override
    protected String authHeader(LlmModelEndpoint endpoint) {
        return endpoint.apiKey();
    }

    @Override
    protected String authHeaderName() {
        return "api-key";
    }
}
