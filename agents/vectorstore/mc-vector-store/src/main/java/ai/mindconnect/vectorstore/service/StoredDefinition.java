package ai.mindconnect.vectorstore.service;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * A store definition as the file and Postgres persistence keep it: the scope as {@code GLOBAL}, {@code AGENT}
 * or {@code SESSION} plus a reference, the owner as a plain string — the shape the records had before the
 * definition knew typed scopes, so what is stored reads as it is.
 */
public record StoredDefinition(
        String name,
        String templateName,
        String embeddingConfig,
        String ingestionWorkflow,
        Map<String, String> metadata,
        String scope,
        String scopeRef,
        String owner,
        Instant createdAt,
        String index
) {

    public static final String GLOBAL = "GLOBAL";
    public static final String AGENT = "AGENT";
    public static final String SESSION = "SESSION";

    public static StoredDefinition from(VectorStoreDefinition definition) {
        String scope = switch (definition.scope()) {
            case StoreScope.Global g -> GLOBAL;
            case StoreScope.Agent a -> AGENT;
            case StoreScope.Session s -> SESSION;
        };
        String scopeRef = switch (definition.scope()) {
            case StoreScope.Global g -> null;
            case StoreScope.Agent a -> a.id().value();
            case StoreScope.Session s -> s.id().value();
        };
        return new StoredDefinition(definition.name(), definition.templateName().orElse(null),
                definition.embeddingConfig(), definition.ingestionWorkflow().orElse(null), definition.metadata(),
                scope, scopeRef, definition.owner().map(UserId::value).orElse(null), definition.createdAt(),
                definition.index().orElse(null));
    }

    /** The definition; a session or agent scope without a valid reference is read as global. */
    public VectorStoreDefinition toDefinition() {
        return new VectorStoreDefinition(name, Optional.ofNullable(templateName), embeddingConfig,
                Optional.ofNullable(ingestionWorkflow), metadata, storeScope(), ownerId(), createdAt,
                Optional.ofNullable(index));
    }

    private StoreScope storeScope() {
        if (scopeRef == null || scopeRef.isBlank()) {
            return StoreScope.GLOBAL;
        }
        try {
            if (SESSION.equalsIgnoreCase(scope)) {
                return StoreScope.session(SessionId.of(scopeRef));
            }
            if (AGENT.equalsIgnoreCase(scope)) {
                return StoreScope.agent(AgentId.of(scopeRef));
            }
        } catch (IllegalArgumentException notAnId) {
            return StoreScope.GLOBAL;
        }
        return StoreScope.GLOBAL;
    }

    private Optional<UserId> ownerId() {
        if (owner == null || owner.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UserId.of(owner));
        } catch (IllegalArgumentException notAnId) {
            return Optional.empty();
        }
    }
}
