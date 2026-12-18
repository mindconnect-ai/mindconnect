package ai.mindconnect.llm.model.port.out;

import ai.mindconnect.llm.model.domain.LlmEmbeddingModelRequest;
import ai.mindconnect.llm.model.domain.LlmModelEndpoint;

import java.util.List;

/**
 * One provider's embedding endpoint: by the gateway once it has resolved a config's
 * name, and by whoever tests a config that is not saved yet.
 */
public interface LlmEmbeddingModel {

    /**
     * Embeds every text, returning vectors in input order. All vectors of one
     * call share the model's dimension.
     */
    List<float[]> embed(LlmModelEndpoint endpoint, LlmEmbeddingModelRequest request);
}
