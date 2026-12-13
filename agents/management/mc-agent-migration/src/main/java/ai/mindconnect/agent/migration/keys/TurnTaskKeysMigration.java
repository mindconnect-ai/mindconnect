package ai.mindconnect.agent.migration.keys;

import java.util.Map;
import java.util.Set;

import ai.mindconnect.agent.migration.Migration;
import ai.mindconnect.agent.migration.keys.StoredDocuments.Kind;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The state of a finished turn task names its keys as the turn and its outcome do: {@code turnStatus}
 * becomes {@code status}, as {@code Turn.status}, and the outcome's {@code inputTokens} and
 * {@code outputTokens} go into its {@code usage}, as {@code TurnOutcome.usage}, with the cached and the
 * reasoning share at zero, which a finished turn's task did not keep.
 *
 * <p>The tasks are the installation's, not a namespace's: it runs once, before the queue opens. A state
 * that has the new key already keeps its value and loses the old one, so a run after one that broke off
 * finds nothing left to do.
 */
public final class TurnTaskKeysMigration implements Migration {

    static final String TURN = "turn";
    static final Map<String, String> STATE = Map.of("turnStatus", "status");
    private static final String INPUT_TOKENS = "inputTokens";
    private static final String OUTPUT_TOKENS = "outputTokens";

    private final StoredDocuments documents;

    public TurnTaskKeysMigration(StoredDocuments documents) {
        this.documents = documents;
    }

    @Override
    public String id() {
        return "turn-task-state-follows-java-names";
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
        int tasks = documents.rewrite(Kind.TASK, Set.of("turnStatus", INPUT_TOKENS), TurnTaskKeysMigration::task);
        return "Renamed turnStatus to status and put the tokens into usage in the state of " + tasks + " turn task(s)";
    }

    /** A task: the state of a turn's, the others as they are. */
    static boolean task(ObjectNode task) {
        if (!TURN.equals(task.path("type").asText()) || !(task.get("state") instanceof ObjectNode state)) {
            return false;
        }
        boolean changed = StoredKeysMigration.renamed(state, STATE);
        return usage(state.get("outcome")) | changed;
    }

    /** The outcome's tokens under {@code usage}, where {@code inputTokens} stood. */
    private static boolean usage(JsonNode node) {
        if (!(node instanceof ObjectNode outcome) || !(outcome.has(INPUT_TOKENS) || outcome.has(OUTPUT_TOKENS))) {
            return false;
        }
        ObjectNode usage = outcome.objectNode();
        usage.put(INPUT_TOKENS, outcome.path(INPUT_TOKENS).asLong());
        usage.put(OUTPUT_TOKENS, outcome.path(OUTPUT_TOKENS).asLong());
        usage.put("cachedInputTokens", 0L);
        usage.put("reasoningTokens", 0L);
        ObjectNode out = outcome.objectNode();
        outcome.fields().forEachRemaining(field -> {
            switch (field.getKey()) {
                case INPUT_TOKENS -> {
                    if (!outcome.has("usage")) out.set("usage", usage);
                }
                case OUTPUT_TOKENS -> { }
                default -> out.set(field.getKey(), field.getValue());
            }
        });
        if (!out.has("usage")) out.set("usage", usage);
        outcome.removeAll();
        outcome.setAll(out);
        return true;
    }
}
