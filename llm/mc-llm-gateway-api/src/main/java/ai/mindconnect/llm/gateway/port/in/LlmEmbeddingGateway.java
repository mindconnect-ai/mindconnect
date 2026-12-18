package ai.mindconnect.llm.gateway.port.in;

import ai.mindconnect.llm.gateway.domain.LlmEmbeddingGatewayRequest;

import java.util.List;

/**
 * Turns texts into embedding vectors through the config the request names —
 * the ingestion side of vector search. Deliberately synchronous and batched:
 * callers (file ingestion) already run off the request thread and want one
 * round trip per chunk batch.
 */
public interface LlmEmbeddingGateway {

    /**
     * Embeds every text, returning vectors in input order. All vectors of one
     * call share the model's dimension; which model that is, the config says.
     */
    List<float[]> embed(LlmEmbeddingGatewayRequest request);
}
