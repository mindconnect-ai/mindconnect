package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.schema.Schema;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.workflow.domain.WorkflowData;

import java.util.Map;

import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.BASE;
import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.segment;

/** Workflow admin UI: the Parameters tab, one row per declared input plus an add control; the parameters are the workflow's typed input and the tool signature an agent's LLM sees. */
final class WorkflowParameterTabComponent {

    private WorkflowParameterTabComponent() {
    }

    static UiNode render(String wf, WorkflowData data) {
        UiStack box = UiStack.of("wf-params:" + wf).gap(6);
        Schema params = data.getParams();
        Map<String, Schema> props = params == null ? Map.of() : params.getProperties();
        if (props.isEmpty()) {
            box.child(UiText.of("wf-params:" + wf + ":empty",
                    "No parameters declared — this workflow runs without inputs."));
        } else {
            props.forEach((name, prop) -> {
                String meta = WorkflowParameterSchemaMapper.typeLabel(prop)
                        + (params.isRequired(name) ? ", required" : "")
                        + (prop.getDefaultValue() != null ? ", default: " + prop.getDefaultValue() : "");
                String desc = prop.getDescription() == null || prop.getDescription().isBlank()
                        ? "" : " — " + prop.getDescription();
                UiStack row = UiStack.of("wf-param:" + wf + ":" + name)
                        .direction(UiStack.Direction.HORIZONTAL).gap(12)
                        .child(UiText.of("wf-param:" + wf + ":" + name + ":text",
                                name + "  (" + meta + ")" + desc))
                        .child(UiAction.secondary("edit-param-" + name, "Edit")
                                .dispatch("GET", BASE + "/" + wf + "/params/" + segment(name) + "/edit"))
                        .child(UiAction.danger("delete-param-" + name, "Delete")
                                .confirm("Delete parameter '" + name + "'?")
                                .dispatch("POST", BASE + "/" + wf + "/params/" + segment(name) + "/delete"));
                box.child(row);
            });
        }
        box.child(UiAction.primary("add-param", "Add parameter").icon("add")
                .dispatch("GET", BASE + "/" + wf + "/params/new"));
        return box;
    }
}
