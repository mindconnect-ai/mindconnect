package ai.mindconnect.agent.migration.keys;

import java.util.Map;
import java.util.Set;

import ai.mindconnect.agent.migration.Migration;
import ai.mindconnect.agent.migration.keys.StoredDocuments.Kind;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The calls of a stored message name the name the model called by the Java name it carries: in each
 * entry of a message's {@code toolCalls}, {@code name} becomes {@code toolName}.
 *
 * <p>A call that has {@code toolName} already keeps its value and loses {@code name}, so a run that
 * broke off runs again without harm. Steering keeps only content, and a turn task keeps a user
 * message and a final answer, which have no calls: neither holds the key.
 */
public final class ToolCallKeysMigration implements Migration {

    static final Map<String, String> TOOL_CALL = Map.of("name", "toolName");

    private final StoredDocuments documents;

    public ToolCallKeysMigration(StoredDocuments documents) {
        this.documents = documents;
    }

    @Override
    public String id() {
        return "tool-calls-follow-java-names";
    }

    @Override
    public String version() {
        return "0.9.0";
    }

    @Override
    public String migrate() {
        int messages = documents.rewrite(Kind.MESSAGE, Set.of("toolCalls"), ToolCallKeysMigration::message);
        return "Renamed the name of tool calls to toolName in " + messages + " message(s)";
    }

    /** A stored message: each of its calls. */
    static boolean message(ObjectNode message) {
        JsonNode calls = message.get("toolCalls");
        boolean changed = false;
        if (calls != null && calls.isArray()) {
            for (JsonNode call : calls) {
                changed |= StoredKeysMigration.renamed(call, TOOL_CALL);
            }
        }
        return changed;
    }
}
