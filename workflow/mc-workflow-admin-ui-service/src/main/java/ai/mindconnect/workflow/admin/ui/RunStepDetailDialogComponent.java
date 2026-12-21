package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiSection;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.workflow.run.WorkflowRunner;

import java.util.Locale;
import java.util.Set;

import static ai.mindconnect.workflow.admin.ui.RunText.stamp;
import static ai.mindconnect.workflow.admin.ui.RunText.valueOrDash;
import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.stepUrl;

/**
 * Workflow admin UI: everything about one executed step as one dialog with tabs: details, log, variable scope and the
 * step instance as JSON. The root's scope is the run's whole end state, so only the declared parameters are its
 * input; a long value collapses behind a summary line on the client, so the user's toggle survives a re-render.
 */
final class RunStepDetailDialogComponent {

    private static final int INLINE_VALUE_LIMIT = 160;

    private RunStepDetailDialogComponent() {
    }

    static UiPatch render(String wf, WorkflowRunner.RunEntry e, Set<String> declaredParams) {
        String id = "run-details";

        UiStack general = UiStack.of(id + ":general").gap(6);
        general.child(UiStack.of(id + ":head")
                .direction(UiStack.Direction.HORIZONTAL).gap(8)
                .child(UiText.of(id + ":type", e.type()).withCssClass("wf-step-type"))
                .child(UiText.of(id + ":state", e.state())
                        .withCssClass("wf-run-state wf-run-state--" + e.state().toLowerCase(Locale.ROOT)))
                .child(UiText.of(id + ":timing", timing(e)).withCssClass("wf-run-meta")));

        String input = "workflow".equals(e.type())
                ? ownVarsFiltered(e.scope(), declaredParams)
                : ownVarsFull(e.scope());
        if (input != null) {
            general.child(labelledCollapsible(id + ":input", "Input", input, "wf-run-result"));
        }
        if (e.error() != null) {
            general.child(labelledCollapsible(id + ":output", "Error", e.error(), "wf-run-error-text"));
        } else {
            general.child(labelledCollapsible(id + ":output", "Output", valueOrDash(e.result()), "wf-run-result"));
        }
        if (e.assignedVar() != null && !e.assignedVar().isBlank()) {
            general.child(labelled(id + ":assigned", "Assigned to", e.assignedVar(), "wf-run-result"));
        }
        if (e.ref() != null) {
            general.child(UiAction.secondary(id + ":definition", "Step Definition")
                    .onClick(UiTrigger.api("GET", stepUrl(wf, e.ref(), ""))));
        }

        var tabs = UiSection.of(id + ":tabs", null)
                .section("details", "Details", general)
                .section("log", "Log", logBody(e))
                .section("scope", "Variable scope",
                        VariableScopeTreeComponent.render("step-scope", e.name() + "  (" + e.type() + ")", e.scope()))
                .section("instance", "StepInstance",
                        UiText.of(id + ":instance", e.instanceJson()).withCssClass("wf-run-json"));
        return WorkflowDialogComponent.open(e.type() + " — " + e.name(), tabs);
    }

    static UiNode logBody(WorkflowRunner.RunEntry entry) {
        UiStack body = UiStack.of("run-log").gap(2);
        if (entry.logs().isEmpty()) {
            body.child(UiText.of("run-log:empty", "This step logged nothing.")
                    .withCssClass("wf-run-result"));
        } else {
            int i = 0;
            for (WorkflowRunner.LogLine line : entry.logs()) {
                body.child(UiText.of("run-log:" + (i++), line.level() + "  " + line.message())
                        .withCssClass("wf-run-log-line"));
            }
        }
        return body;
    }

    private static String timing(WorkflowRunner.RunEntry e) {
        return stamp(e.startTime()) + "  →  " + stamp(e.endTime())
                + "   ·   " + e.durationInMs() + " ms";
    }

    private static UiNode labelledCollapsible(String id, String label, String value, String valueClass) {
        if (value == null || (value.length() <= INLINE_VALUE_LIMIT && !value.contains("\n"))) {
            return labelled(id, label, value, valueClass);
        }
        String firstLine = value.strip();
        int newline = firstLine.indexOf('\n');
        if (newline >= 0) firstLine = firstLine.substring(0, newline);
        if (firstLine.length() > 90) firstLine = firstLine.substring(0, 90);
        String summary = label + " (" + readableSize(value.length()) + ")  " + firstLine + "…";
        UiList list = UiList.of(id, null).withCssClass("wf-run-collapsible");
        list.item(UiList.Item.of(id + ":item", label)
                .content(UiText.of(id + ":v", value).withCssClass(valueClass))
                .collapsibleClient(summary, id + ":sum"));
        return list;
    }

    private static String readableSize(int chars) {
        return chars < 1024 ? chars + " chars" : String.format("%.1f KB", chars / 1024.0);
    }

    private static UiNode labelled(String id, String label, String value, String valueClass) {
        return UiStack.of(id).direction(UiStack.Direction.HORIZONTAL).gap(6)
                .child(UiText.of(id + ":k", label).withCssClass("wf-run-label"))
                .child(UiText.of(id + ":v", value).withCssClass(valueClass));
    }

    private static String ownVarsFiltered(WorkflowRunner.ScopeSnapshot scope, Set<String> names) {
        if (scope == null || scope.variables().isEmpty() || names.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (WorkflowRunner.VarSnapshot var : scope.variables()) {
            if (var.name() == null || !names.contains(var.name())) continue;
            String value = var.hasEntries() ? "[" + var.value() + "]" : var.value();
            if (sb.length() > 0) sb.append('\n');
            sb.append(var.name()).append(" = ").append(value);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private static String ownVarsFull(WorkflowRunner.ScopeSnapshot scope) {
        if (scope == null || scope.variables().isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (WorkflowRunner.VarSnapshot var : scope.variables()) {
            if (var.name() == null || var.name().isBlank() || "env".equals(var.name())) continue;
            String value = var.hasEntries() ? "[" + var.value() + "]" : var.value();
            if (sb.length() > 0) sb.append('\n');
            sb.append(var.name()).append(" = ").append(value);
        }
        return sb.length() == 0 ? null : sb.toString();
    }
}
