package ai.mindconnect.agent.migration.turn;

import java.util.Set;

import ai.mindconnect.agent.migration.Migration;
import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.migration.keys.StoredDocuments.Kind;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The outcome a finished turn task keeps, in the form it is read now: the status {@code WAITING_FOR_TOOLS}
 * becomes {@code WAITING}, its name since; and a completed turn that kept its answer as plain
 * {@code text} keeps it as its {@code answer}, an assistant message without id, as {@code TurnMessage}
 * writes it.
 *
 * <p>The tasks are the installation's, not a namespace's: it runs once, before the queue opens. What is in
 * the current form already it leaves.
 */
public final class TurnTaskOutcomeMigration implements Migration {

    private static final String WAITING_FOR_TOOLS = "WAITING_FOR_TOOLS";

    private final StoredDocuments documents;

    public TurnTaskOutcomeMigration(StoredDocuments documents) {
        this.documents = documents;
    }

    @Override
    public String id() {
        return "turn-task-outcome-current-form";
    }

    @Override
    public boolean installationWide() {
        return true;
    }

    @Override
    public String version() {
        return "0.9.0";
    }

    @Override
    public String migrate() {
        int tasks = documents.rewrite(Kind.TASK, Set.of(WAITING_FOR_TOOLS, "text"), TurnTaskOutcomeMigration::task);
        return "Rewrote the outcome of " + tasks + " turn task(s) from WAITING_FOR_TOOLS or a text-only answer";
    }

    /** A turn task: the outcome its state keeps. */
    static boolean task(ObjectNode task) {
        if (!"turn".equals(task.path("type").asText())
                || !(task.path("state").get("outcome") instanceof ObjectNode outcome)) {
            return false;
        }
        boolean changed = false;
        if (WAITING_FOR_TOOLS.equals(outcome.path("status").asText())) {
            outcome.put("status", "WAITING");
            changed = true;
        }
        JsonNode text = outcome.get("text");
        if ("COMPLETED".equals(outcome.path("status").asText()) && text != null && text.isTextual()
                && !outcome.path("answer").isObject()) {
            ObjectNode answer = outcome.objectNode();
            answer.putNull("id");
            answer.putNull("turnId");
            answer.put("type", "ASSISTANT");
            answer.putArray("content").addObject().put("kind", "text").put("text", text.asText());
            answer.putArray("toolCalls");
            answer.putObject("metadata");
            outcome.remove("text");
            outcome.set("answer", answer);
            changed = true;
        }
        return changed;
    }
}
