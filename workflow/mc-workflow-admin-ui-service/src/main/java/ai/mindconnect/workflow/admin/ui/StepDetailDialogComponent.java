package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiIcon;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.workflow.domain.StepData;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.stepUrl;

/** Workflow admin UI: the dialog that shows one step's definition; it walks the step's JSON shape, so every type, plugins included, is covered without a view per type. */
final class StepDetailDialogComponent {

    private static final Set<String> RENDERED_ELSEWHERE = Set.of("name", "type", "steps", "conditions", "elseBlock");

    private final StepJsonMapper stepJsonMapper;

    StepDetailDialogComponent(StepJsonMapper stepJsonMapper) {
        this.stepJsonMapper = stepJsonMapper;
    }

    UiPatch render(String wf, String ref, StepData step) {
        UiStack head = UiStack.of("step-detail-head")
                .direction(UiStack.Direction.HORIZONTAL).gap(10)
                .child(UiIcon.of("step-detail-icon",
                        WorkflowUiBuilder.iconFor(step.getType())))
                .child(UiText.of("step-detail-type", step.getType()));
        head.withCssClass("wf-detail-head");
        String var = step.getAssignResultToVar();
        if (var != null && !var.isBlank()) {
            head.child(UiText.of("step-detail-var", "→ " + var).withCssClass("wf-step-var"));
        }

        UiDetail detail = UiDetail.of("step-detail", null);
        List<UiNode> blocks = new ArrayList<>();
        for (var entry : stepJsonMapper.toMap(step).entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value == null || RENDERED_ELSEWHERE.contains(key)) continue;
            if (value instanceof Map<?, ?> map) {
                if (!map.isEmpty()) addDetailBlock(blocks, key, stepJsonMapper.prettyValue(value));
            } else if (value instanceof List<?> list) {
                if (!list.isEmpty()) addDetailBlock(blocks, key, stepJsonMapper.prettyValue(value));
            } else {
                String text = String.valueOf(value);
                if (text.isBlank()) continue;
                if (text.contains("\n") || text.length() > 80) {
                    addDetailBlock(blocks, key, text);
                } else {
                    detail.field(UiField.text(key, humanize(key), text));
                }
            }
        }

        UiStack body = UiStack.of("step-detail-page").child(head);
        if (!detail.getFields().isEmpty()) body.child(detail);
        blocks.forEach(body::child);
        UiStack actionStack = UiStack.of("step-detail-actions")
                .direction(UiStack.Direction.HORIZONTAL).gap(8)
                .child(UiAction.primary("edit", "Edit").icon("edit")
                        .onClick(UiTrigger.api("GET", stepUrl(wf, ref, "edit"))))
                .child(UiAction.secondary("json", "JSON").icon("code")
                        .onClick(UiTrigger.api("GET", stepUrl(wf, ref, "json"))));
        body.child(actionStack);
        return WorkflowDialogComponent.open(step.getName(), body);
    }

    private static void addDetailBlock(List<UiNode> blocks, String key, String text) {
        blocks.add(UiText.of("step-detail-label:" + key, humanize(key))
                .withCssClass("wf-detail-label"));
        blocks.add(UiText.of("step-detail-block:" + key, text)
                .withCssClass("wf-detail-block"));
    }

    private static String humanize(String key) {
        String spaced = key.replaceAll("([a-z0-9])([A-Z])", "$1 $2").toLowerCase();
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }
}
