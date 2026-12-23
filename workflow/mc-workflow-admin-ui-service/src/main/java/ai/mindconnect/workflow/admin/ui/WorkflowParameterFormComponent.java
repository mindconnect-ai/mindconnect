package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.schema.Schema;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiTrigger;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.BASE;
import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.segment;

/** Workflow admin UI: the form that adds or edits one workflow parameter; no original name means "add", and the type select re-submits the form so the dialog shows that type's fields and keeps what was typed. */
final class WorkflowParameterFormComponent {

    private WorkflowParameterFormComponent() {
    }

    static UiForm render(String wf, String originalName, Schema prop, boolean required) {
        return render(wf, originalName, originalName, prop, required);
    }

    static UiForm renderFrom(String wf, String originalName, Map<String, Object> form) {
        Schema prop = WorkflowParameterSchemaMapper.schemaFrom(form);
        boolean required = Boolean.parseBoolean(String.valueOf(form.get("required")));
        Object typedName = form.get("name");
        String nameValue = typedName == null || String.valueOf(typedName).isBlank()
                ? originalName : String.valueOf(typedName).trim();
        return render(wf, originalName, nameValue, prop, required);
    }

    private static UiForm render(String wf, String originalName, String nameValue, Schema prop, boolean required) {
        boolean isNew = originalName == null;
        String formId = "param-form:" + wf;
        String type = prop == null ? "string" : WorkflowParameterSchemaMapper.typeValue(prop);
        String refreshUrl = isNew ? BASE + "/" + wf + "/params/form"
                                  : BASE + "/" + wf + "/params/" + segment(originalName) + "/form";

        UiForm form = UiForm.of(formId, isNew ? "Add parameter" : "Edit parameter");
        form.field(UiField.text("name", "Name", nameValue)
                .asEditable().asRequired()
                .hint("The input's key — also the argument name an agent's LLM uses"));
        form.field(UiField.select("type", "Type", type, paramTypeOptions())
                .asEditable().asRequired()
                .onChange(UiTrigger.api("POST", refreshUrl, formId)));
        if ("enum".equals(type)) {
            form.field(UiField.text("enumValues", "Enum values",
                            prop != null && prop.getType() == Schema.Type.ENUM
                                    ? String.join(", ", prop.getEnumValues()) : null)
                    .asEditable().asRequired()
                    .hint("Comma-separated list of the allowed values"));
        }
        if ("array".equals(type)) {
            String itemType = prop != null && prop.getItems() != null
                    ? prop.getItems().getType().name().toLowerCase(Locale.ROOT) : "string";
            form.field(UiField.select("itemType", "Item type", itemType, itemTypeOptions())
                    .asEditable()
                    .hint("The type of each array element"));
        }
        form.field(UiField.text("description", "Description",
                        prop == null ? null : prop.getDescription())
                .asEditable()
                .hint("Shown in run forms and in the LLM tool schema"));
        if (!"array".equals(type) && !"object".equals(type)) {
            form.field(UiField.text("defaultValue", "Default value",
                            prop == null || prop.getDefaultValue() == null
                                    ? null : String.valueOf(prop.getDefaultValue()))
                    .asEditable());
        }
        form.field(UiField.bool("required", "Required", required).asEditable());
        String saveUrl = isNew ? BASE + "/" + wf + "/params/create"
                               : BASE + "/" + wf + "/params/" + segment(originalName) + "/save";
        form.action(UiAction.primary("save", "Save").icon("save").dispatch("POST", saveUrl, formId));
        form.action(UiAction.secondary("cancel", "Cancel").icon("cancel")
                .dispatch("POST", BASE + "/" + wf + "/close-dialog"));
        return form;
    }

    private static List<UiField.Option> paramTypeOptions() {
        return List.of(
                UiField.Option.of("string", "string"),
                UiField.Option.of("multiline", "string (multiline)"),
                UiField.Option.of("path", "file path (with chooser)"),
                UiField.Option.of("integer", "integer"),
                UiField.Option.of("number", "number"),
                UiField.Option.of("boolean", "boolean"),
                UiField.Option.of("enum", "enum"),
                UiField.Option.of("array", "array (JSON)"),
                UiField.Option.of("object", "object (JSON)"));
    }

    private static List<UiField.Option> itemTypeOptions() {
        return List.of(
                UiField.Option.of("string", "string"),
                UiField.Option.of("integer", "integer"),
                UiField.Option.of("number", "number"),
                UiField.Option.of("boolean", "boolean"),
                UiField.Option.of("object", "object (JSON)"));
    }
}
