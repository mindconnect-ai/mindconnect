package ai.mindconnect.llm.model.api.domain;

/**
 * Where a model sends a call and with which key: the access data, kept apart from
 * what is asked, so that a request can be logged or traced without the secret. The
 * key is resolved — no placeholder, no ciphertext — which is why {@link #toString()}
 * never shows it.
 *
 * @param baseUrl the provider's API root without the {@code /v1/…} path a model appends;
 *                the provider's default already filled in where the config named none
 * @param apiKey  the plain key, or {@code null} for a server that takes none
 */
public record LlmModelEndpoint(String baseUrl, String apiKey) {

    @Override
    public String toString() {
        return "LlmModelEndpoint[baseUrl=" + baseUrl + ", apiKey=" + (apiKey == null || apiKey.isBlank() ? "none" : "***") + "]";
    }
}
