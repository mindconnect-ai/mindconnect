package ai.mindconnect.agent.migration.keys;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import ai.mindconnect.agent.migration.Migration;
import ai.mindconnect.agent.migration.keys.StoredDocuments.Kind;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Stored keys renamed to the Java names they carry. In a session's metadata {@code workingDir},
 * {@code additionalDirs} and {@code attachedFiles} become {@code workingDirectory},
 * {@code additionalDirectories} and {@code attachments}. In an agent definition, the stored
 * agent's and a session's own copy alike, {@code callableByAgents} and {@code responseReviewers}
 * become {@code callable} and {@code reviewers}; in each tool binding {@code agentToolId} becomes
 * {@code toolBindingId}, and in its overrides {@code params} and {@code requiredParams} become
 * {@code fixedParameters} and {@code requiredParameters}.
 *
 * <p>A document that has the new key already keeps its value and loses the old one, so a run that
 * broke off runs again without harm. Queued tasks are not rewritten: their readers still read the
 * old keys.
 */
public final class StoredKeysMigration implements Migration {

    static final Map<String, String> SESSION_METADATA = Map.of(
            "workingDir", "workingDirectory",
            "additionalDirs", "additionalDirectories",
            "attachedFiles", "attachments");
    static final Map<String, String> AGENT_METADATA = Map.of(
            "callableByAgents", "callable",
            "responseReviewers", "reviewers");
    static final Map<String, String> BINDING_METADATA = Map.of("agentToolId", "toolBindingId");
    static final Map<String, String> BINDING_OVERRIDES = Map.of(
            "params", "fixedParameters",
            "requiredParams", "requiredParameters");

    private final StoredDocuments documents;

    public StoredKeysMigration(StoredDocuments documents) {
        this.documents = documents;
    }

    @Override
    public String id() {
        return "stored-keys-follow-java-names";
    }

    @Override
    public String version() {
        return "0.9.0";
    }

    @Override
    public String migrate() {
        Set<String> agentKeys = keys(AGENT_METADATA, BINDING_METADATA, BINDING_OVERRIDES);
        Set<String> sessionKeys = keys(SESSION_METADATA, AGENT_METADATA, BINDING_METADATA, BINDING_OVERRIDES);
        int sessions = documents.rewrite(Kind.SESSION, sessionKeys, StoredKeysMigration::session);
        int agents = documents.rewrite(Kind.MANAGED_AGENT, agentKeys, StoredKeysMigration::managedAgent);
        return "Renamed stored keys to the Java names in " + sessions + " session(s) and " + agents
                + " managed agent(s)";
    }

    /** A stored session: its metadata and its agent. */
    static boolean session(ObjectNode session) {
        boolean changed = renamed(session.get("metadata"), SESSION_METADATA);
        return agentDefinition(session.get("agent")) | changed;
    }

    /** A stored managed agent: its definition. */
    static boolean managedAgent(ObjectNode agent) {
        return agentDefinition(agent.get("definition"));
    }

    private static boolean agentDefinition(JsonNode definition) {
        if (!(definition instanceof ObjectNode agent)) {
            return false;
        }
        boolean changed = renamed(agent.get("metadata"), AGENT_METADATA);
        JsonNode tools = agent.get("tools");
        if (tools != null && tools.isArray()) {
            for (JsonNode tool : tools) {
                JsonNode metadata = tool.get("metadata");
                changed |= renamed(metadata, BINDING_METADATA);
                changed |= renamed(metadata == null ? null : metadata.get("overrides"), BINDING_OVERRIDES);
            }
        }
        return changed;
    }

    /**
     * Each old key of {@code renames} in {@code node} under its new name, where the field stood; a
     * new key that is there already wins over the old one, which goes.
     */
    static boolean renamed(JsonNode node, Map<String, String> renames) {
        if (!(node instanceof ObjectNode object) || renames.keySet().stream().noneMatch(object::has)) {
            return false;
        }
        ObjectNode out = object.objectNode();
        object.fields().forEachRemaining(field -> {
            String renamed = renames.get(field.getKey());
            if (renamed == null) {
                out.set(field.getKey(), field.getValue());
            } else if (!object.has(renamed)) {
                out.set(renamed, field.getValue());
            }
        });
        object.removeAll();
        object.setAll(out);
        return true;
    }

    @SafeVarargs
    private static Set<String> keys(Map<String, String>... renames) {
        Set<String> keys = new LinkedHashSet<>();
        for (Map<String, String> each : renames) {
            keys.addAll(each.keySet());
        }
        return keys;
    }
}
