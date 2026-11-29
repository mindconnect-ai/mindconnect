package ai.mindconnect.llm.model.api.port.out;

import ai.mindconnect.llm.model.api.domain.LlmModelEndpoint;

import java.util.List;

/**
 * One provider's embedding endpoint: by the gateway once it has resolved a config's
 * name, and by whoever tests a config that is not saved yet. An embedding call needs
 * no more than where, which model and what, so it takes those as they are.
 */
public interface LlmEmbeddingModel {

    /**
     * Embeds every text, returning vectors in input order. All vectors of one
     * call share the model's dimension.
     *
     * @param model the embedding model's name at the provider (e.g.
     *              {@code text-embedding-nomic-embed-text-v1.5} in LM Studio)
     */
    List<float[]> embed(LlmModelEndpoint endpoint, String model, List<String> texts);
}
