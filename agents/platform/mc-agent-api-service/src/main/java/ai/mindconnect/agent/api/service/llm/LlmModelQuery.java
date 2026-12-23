package ai.mindconnect.agent.api.service.llm;

import ai.mindconnect.llm.management.domain.LlmModelProvider;

/**
 * Whose models to list before a config is saved: the provider as a config names it, and where and with which key
 * to ask. {@code apiKey} sent as the mask means the key of the stored config {@code configId}, which is only sent
 * to that config's own base URL.
 */
public record LlmModelQuery(LlmModelProvider provider, String baseUrl, String apiKey, String configId) {
}
