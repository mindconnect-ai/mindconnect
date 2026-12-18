package ai.mindconnect.namespace.service;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A namespace record as the stores keep it, in JSON, with the grants this version does not know: a
 * grant whose kind or action a newer version brought. Such a grant is left out when the record is read,
 * so it takes part in no access decision and is offered nowhere, and is logged the first time it is
 * read. It is written back as it was whenever the record is saved: a grant dropped here would leave
 * its definition open to every member once the newer version runs again.
 */
public final class NamespaceJson {

    private static final Logger log = LoggerFactory.getLogger(NamespaceJson.class);

    private static final String GRANTS = "grants";

    private final ObjectMapper json;
    private final Set<String> reported = ConcurrentHashMap.newKeySet();

    public NamespaceJson(ObjectMapper json) {
        this.json = Objects.requireNonNull(json, "json");
    }

    /** The record {@code stored} holds, without the grants this version does not know. */
    public NamespaceDefinition read(JsonNode stored) {
        JsonNode grants = stored.path(GRANTS);
        JsonNode readable = stored;
        if (grants.isArray() && !unknown(grants).isEmpty()) {
            ObjectNode copy = stored.deepCopy();
            ArrayNode known = copy.putArray(GRANTS);
            for (JsonNode grant : grants) {
                if (known(grant)) {
                    known.add(grant);
                } else {
                    report(stored.path("id").asText(), grant);
                }
            }
            readable = copy;
        }
        try {
            return json.convertValue(readable, NamespaceDefinition.class);
        } catch (IllegalArgumentException unreadable) {
            throw new IllegalArgumentException("Cannot read the record of namespace '" + stored.path("id").asText()
                    + "': " + unreadable.getMessage(), unreadable);
        }
    }

    /** {@code namespace} as the stores keep it, followed by the grants of {@code stored} this version does not know. */
    public ObjectNode write(NamespaceDefinition namespace, Optional<? extends JsonNode> stored) {
        ObjectNode document = json.valueToTree(namespace);
        stored.ifPresent(earlier -> ((ArrayNode) document.get(GRANTS)).addAll(unknown(earlier.path(GRANTS))));
        return document;
    }

    private static ArrayNode unknown(JsonNode grants) {
        ArrayNode unknown = JsonNodeFactory.instance.arrayNode();
        for (JsonNode grant : grants) {
            if (!known(grant)) unknown.add(grant);
        }
        return unknown;
    }

    /**
     * Whether this version knows the grant's kind and action. A grant it cannot read for another reason —
     * no kind, a grantee that names nobody — is not one of these, and fails as it always did.
     */
    private static boolean known(JsonNode grant) {
        return knows(grant.path("kind"), AccessGrant.Kind.values())
                && knows(grant.path("action"), AccessAction.values());
    }

    private static boolean knows(JsonNode value, Enum<?>[] constants) {
        return !value.isTextual() || Arrays.stream(constants).anyMatch(constant -> constant.name().equals(value.asText()));
    }

    private void report(String namespace, JsonNode grant) {
        if (reported.add(namespace + " " + grant)) {
            log.warn("Namespace '{}' holds a grant of a kind or action this version does not know (kind {}, name {},"
                            + " action {}): kept as it is, and ignored here", namespace, grant.path("kind").asText(),
                    grant.path("name").asText(), grant.path("action").asText());
        }
    }
}
