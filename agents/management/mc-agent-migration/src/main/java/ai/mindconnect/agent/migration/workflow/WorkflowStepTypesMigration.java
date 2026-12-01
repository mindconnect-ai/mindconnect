package ai.mindconnect.agent.migration.workflow;

import java.util.Map;
import java.util.Set;

import ai.mindconnect.agent.migration.Migration;
import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.migration.keys.StoredDocuments.Kind;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Workflow definitions name each step's type by its type id in {@code "type"}, first, instead of
 * by its Java class in {@code "@class"}. A class this migration does not know, such as a step a
 * plugin brings, keeps its class name as the id, which the workflow store still reads.
 *
 * <p>Instances of running or halted workflows are not rewritten: they hold no step, only the
 * definition's fingerprint, which is built from the type ids and is the same before and after.
 */
public final class WorkflowStepTypesMigration implements Migration {

    /** The step classes of the versions before, and the type id each has now. Fixed: these are what was stored. */
    static final Map<String, String> TYPE_IDS = Map.ofEntries(
            Map.entry("ai.mindconnect.workflow.domain.WorkflowData", "workflow"),
            Map.entry("ai.mindconnect.workflow.domain.BlockData", "block"),
            Map.entry("ai.mindconnect.workflow.domain.ForEachData", "foreach"),
            Map.entry("ai.mindconnect.workflow.domain.IfData", "if"),
            Map.entry("ai.mindconnect.workflow.domain.HaltData", "halt"),
            Map.entry("ai.mindconnect.workflow.domain.JumpToData", "jumpto"),
            Map.entry("ai.mindconnect.workflow.domain.AssignVariablesData", "assignvariables"),
            Map.entry("ai.mindconnect.workflow.domain.CallWorkflowData", "callworkflow"),
            Map.entry("ai.mindconnect.workflow.domain.CodeData", "code"),
            Map.entry("ai.mindconnect.workflow.domain.HttpCallData", "httpcall"),
            Map.entry("ai.mindconnect.workflow.step.form.FormStepData", "formstep"),
            Map.entry("ai.mindconnect.agent.tools.workflow.step.AgentCallData", "agentcall"),
            Map.entry("ai.mindconnect.agent.tools.workflow.step.ToolCallData", "toolcall"),
            Map.entry("ai.mindconnect.agent.tools.workflow.step.SandboxCodeData", "sandboxcode"));

    private static final String STORED_CLASS = "@class";
    private static final String TYPE = "type";

    private final StoredDocuments documents;

    public WorkflowStepTypesMigration(StoredDocuments documents) {
        this.documents = documents;
    }

    @Override
    public String id() {
        return "workflow-steps-by-type-id";
    }

    @Override
    public String version() {
        return "0.9.0";
    }

    @Override
    public String migrate() {
        int workflows = documents.rewrite(Kind.WORKFLOW, Set.of(STORED_CLASS), WorkflowStepTypesMigration::rewrite);
        return "Named the steps by type id in " + workflows + " workflow(s)";
    }

    /** Every step in {@code node} and below it named by type id; whether one was named by class. */
    static boolean rewrite(JsonNode node) {
        boolean changed = false;
        if (node instanceof ObjectNode object && object.get(STORED_CLASS) instanceof JsonNode stored
                && stored.isTextual()) {
            ObjectNode out = object.objectNode();
            out.put(TYPE, TYPE_IDS.getOrDefault(stored.asText(), stored.asText()));
            object.fields().forEachRemaining(field -> {
                if (!field.getKey().equals(STORED_CLASS) && !field.getKey().equals(TYPE)) {
                    out.set(field.getKey(), field.getValue());
                }
            });
            object.removeAll();
            object.setAll(out);
            changed = true;
        }
        for (JsonNode child : node) {
            changed |= rewrite(child);
        }
        return changed;
    }
}
