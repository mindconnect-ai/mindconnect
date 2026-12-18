package ai.mindconnect.agent.migration.memory;

import java.util.Set;

import ai.mindconnect.agent.migration.Migration;
import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.migration.keys.StoredDocuments.Kind;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Removes the memory setting {@code {"strategy": "window"}} and nothing else from stored agent
 * definitions: the stored agents' and the copies sessions keep, a chat's own and a sub-agent's alike.
 * The admin UI's agent form wrote exactly this for an agent without a setting when it was saved, so
 * the agent had it without anyone choosing it; without it, the agent gets the default. A window with
 * any other key is a choice and stays.
 *
 * <p>Queued turns are not rewritten: a turn runs on the definition it was submitted with, and
 * {@code window} is what such an agent ran on until now.
 */
public final class FormWindowMemoryMigration implements Migration {

    private static final String MEMORY = "memory";

    private final StoredDocuments documents;

    public FormWindowMemoryMigration(StoredDocuments documents) {
        this.documents = documents;
    }

    @Override
    public String id() {
        return "memory-window-the-agent-form-wrote";
    }

    @Override
    public String version() {
        return "0.9.0";
    }

    @Override
    public String migrate() {
        int sessions = documents.rewrite(Kind.SESSION, Set.of(MEMORY), session -> removed(session.get("agent")));
        int agents = documents.rewrite(Kind.MANAGED_AGENT, Set.of(MEMORY), agent -> removed(agent.get("definition")));
        return "Removed the memory setting the agent form wrote by itself from " + sessions + " session(s) and "
                + agents + " managed agent(s)";
    }

    /** Whether {@code definition} held the form's setting, which it no longer does. */
    static boolean removed(JsonNode definition) {
        if (definition != null && definition.get("metadata") instanceof ObjectNode metadata
                && writtenByTheForm(metadata.get(MEMORY))) {
            metadata.remove(MEMORY);
            return true;
        }
        return false;
    }

    private static boolean writtenByTheForm(JsonNode memory) {
        return memory instanceof ObjectNode setting && setting.size() == 1
                && setting.get("strategy") instanceof JsonNode strategy && strategy.isTextual()
                && strategy.asText().equalsIgnoreCase("window");
    }
}
