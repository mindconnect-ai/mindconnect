package ai.mindconnect.agent.api.rest.controller;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.vectorstore.domain.EntitySelector;
import ai.mindconnect.vectorstore.domain.MetadataFilter;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.TextChunk;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;

/**
 * The request and answer bodies of {@link VectorStoreApiController} that are its own: HTTP shapes nothing else uses.
 * Nested, so the OpenAPI schemas keep their simple names.
 */
public final class VectorStoreApiBodies {

    private VectorStoreApiBodies() {
    }

    /**
     * @param entities  only these entries of the store — {@code {"id": …}} plus {@code type},
     *                  {@code source}, {@code container} where the id alone is ambiguous; omit for all
     * @param filters   metadata conditions {@code {"key", "op", "values"}}: {@code op} {@code eq} on any key;
     *                  {@code in}, {@code gte}, {@code lte} on keys declared as metadata fields
     */
    public record SearchRequest(String query, Integer limit, List<EntitySelector> entities, List<MetadataFilter> filters) {}

    public record CreateStoreRequest(String name, String template) {}

    public record IngestRequest(String fileId) {}

    public record IngestResult(String fileId, String summary) {}

    public record DocumentRequest(List<TextChunk> chunks) {}

    /**
     * A store as the API shows it: the {@code template} it was made from, as a request names it, the scope as
     * {@code global}, {@code agent} or {@code session} with the agent's or session's id as {@code scopeRef}, and the
     * {@code userId} it belongs to.
     */
    public record StoreView(String name, String template, String embeddingConfig, String ingestionWorkflow,
                            Map<String, String> metadata, String scope, String scopeRef, String userId,
                            Instant createdAt, String index) {

        public static StoreView of(VectorStoreDefinition definition) {
            String scope = switch (definition.scope()) {
                case StoreScope.Global global -> "global";
                case StoreScope.Agent agent -> "agent";
                case StoreScope.Session session -> "session";
            };
            String scopeRef = switch (definition.scope()) {
                case StoreScope.Global global -> null;
                case StoreScope.Agent agent -> agent.id().value();
                case StoreScope.Session session -> session.id().value();
            };
            return new StoreView(definition.name(), definition.templateName().orElse(null),
                    definition.embeddingConfig(), definition.ingestionWorkflow().orElse(null), definition.metadata(),
                    scope, scopeRef,
                    definition.owner().map(UserId::value).orElse(null), definition.createdAt(),
                    definition.effectiveIndex());
        }
    }
}
