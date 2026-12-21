package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.schema.Schema;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiIcon;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiSection;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.domain.HaltData;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshots;
import ai.mindconnect.workflow.run.WorkflowRunner;

import java.util.Locale;
import java.util.Set;

import static ai.mindconnect.workflow.admin.ui.RunText.valueOrDash;
import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.BASE;
import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.instanceUrl;
import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.runStepUrl;
import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.runUrl;

/**
 * Workflow admin UI: a finished or halted run as a page, the step trace first and the outcome last. Each executed step
 * is one line with what it ran inside itself indented beneath, so a run reads as the workflow it came from; a state
 * shows only when it is not plain success. The report is parked in the run store, so the per-step dialogs have
 * something to fetch. A halted run shows the resume form beside its log.
 */
final class RunTracePage {

    private final WorkflowAdminService service;
    private final RunStore runStore;
    private final ResumeFormComponent resumeForm;

    RunTracePage(WorkflowAdminService service, RunStore runStore, ResumeFormComponent resumeForm) {
        this.service = service;
        this.runStore = runStore;
        this.resumeForm = resumeForm;
    }

    static String nodeId(String wf) {
        return "run:" + wf;
    }

    UiPage render(String wf, WorkflowRunner.RunReport report) {
        String runId = runStore.put(report);

        String base = nodeId(wf);
        UiList header = UiList.of(base + ":header", wf).icon("workflow");
        header.action(UiAction.secondary(base + ":back", "Back to workflow").icon("back")
                .onClick(UiTrigger.go(BASE + "/" + wf)));
        header.action(UiAction.secondary(base + ":scope", "Variable scope")
                .onClick(UiTrigger.api("GET", runUrl(wf, runId, "scope"))));
        header.action(UiAction.primary(base + ":rerun", "Run again").icon("refresh")
                .onClick(UiTrigger.go(BASE + "/" + wf + "/run")));

        UiStack page = UiStack.of(base + ":trace");
        page.withCssClass("wf-body");

        for (WorkflowRunner.RunEntry e : report.roots()) {
            page.child(runStepNode(wf, runId, base, e));
        }

        page.child(outcomeBanner(base, report));

        UiStack actionStack = UiStack.of(base + ":actions")
                .direction(UiStack.Direction.HORIZONTAL).gap(8);
        if (report.outcome() == WorkflowRunner.Outcome.HALTED && report.instanceId() != null) {
            try {
                WorkflowData data = service.require(wf);
                WorkflowInstanceSnapshot snapshot = service.requireInstance(wf, report.instanceId());
                HaltData halt = WorkflowInstanceSnapshots.pendingHalt(data, snapshot).orElse(null);
                String resumeUrl = instanceUrl(wf, report.instanceId(), "resume/start");
                UiForm form = resumeForm.render(halt, data, snapshot, resumeUrl);
                var tabs = UiSection.of(base + ":halt-tabs", null)
                        .section("resume", "Resume", form)
                        .section("log", "Log", page);
                UiStack halted = UiStack.of(base + ":halted").gap(8).child(header).child(tabs);
                return UiPage.of(BASE + "/" + wf + "/run", halted);
            } catch (RuntimeException snapshotUnreadable) {
                actionStack.child(UiAction.primary("continue", "Continue this run").icon("forward")
                        .dispatch("POST", instanceUrl(wf, report.instanceId(), "continue")));
            }
        }
        if (!actionStack.getChildren().isEmpty()) {
            page.child(actionStack);
        }

        return UiPage.of(BASE + "/" + wf + "/run",
                UiStack.of(base).gap(8).child(header).child(page));
    }

    Set<String> declaredParams(String wf) {
        try {
            Schema params = service.require(wf).getParams();
            return params != null && params.getProperties() != null
                    ? params.getProperties().keySet() : Set.of();
        } catch (RuntimeException ignored) {
            return Set.of();
        }
    }

    private UiNode runStepNode(String wf, String runId, String base, WorkflowRunner.RunEntry e) {
        String rid = base + ":" + e.index();
        UiNode card = runStepCard(wf, runId, rid, e.index(), e);

        if (e.children().isEmpty()) {
            return card;
        }
        UiStack inner = UiStack.of(rid + ":children");
        inner.withCssClass("wf-nested");
        for (WorkflowRunner.RunEntry child : e.children()) {
            inner.child(runStepNode(wf, runId, base, child));
        }
        UiStack group = UiStack.of(rid + ":group").child(card).child(inner);
        group.withCssClass("wf-step-group");
        return group;
    }

    private UiNode runStepCard(String wf, String runId, String rid, int index, WorkflowRunner.RunEntry e) {
        UiStack row = UiStack.of(rid)
                .direction(UiStack.Direction.HORIZONTAL).gap(10)
                .child(UiIcon.of(rid + ":icon",
                                WorkflowUiBuilder.iconFor(e.type()))
                        .withCssClass("wf-step-icon"))
                .child(UiText.of(rid + ":type", e.type()).withCssClass("wf-step-type"))
                .child(UiAction.link(rid + ":open", e.name())
                        .onClick(UiTrigger.api("GET", runStepUrl(wf, runId, index, "details")))
                        .withCssClass("wf-step-name"))
                .child(UiText.of(rid + ":duration", e.durationInMs() + " ms")
                        .withCssClass("wf-run-meta"));
        if (!"FINISHED".equals(e.state())) {
            row.child(UiText.of(rid + ":state", e.state())
                    .withCssClass("wf-run-state wf-run-state--" + e.state().toLowerCase(Locale.ROOT)));
        }
        if (e.error() == null && e.assignedVar() != null && !e.assignedVar().isBlank()) {
            String assigned = valueOrDash(e.result());
            if (assigned.length() > 60) {
                assigned = assigned.substring(0, 60) + "…";
            }
            row.child(UiText.of(rid + ":assign", "→ " + e.assignedVar() + " = " + assigned)
                    .withCssClass("wf-step-var"));
        }
        row.withCssClass("wf-step");
        return row;
    }

    private UiNode outcomeBanner(String base, WorkflowRunner.RunReport report) {
        String headline;
        String detail;
        String modifier;
        switch (report.outcome()) {
            case SUCCESS -> {
                headline = "✓ Success";
                detail = "Result: " + valueOrDash(report.result());
                modifier = "success";
            }
            case HALTED -> {
                headline = "⏸ Halted";
                detail = "The workflow suspended at a halt step and can be continued."
                        + (report.result() == null ? "" : " Result so far: " + report.result());
                modifier = "halted";
            }
            default -> {
                headline = "✗ Failed";
                detail = report.error();
                modifier = "error";
            }
        }
        UiStack banner = UiStack.of(base + ":outcome").gap(4)
                .child(UiText.of(base + ":outcome:headline", headline)
                        .withCssClass("wf-run-outcome-headline"))
                .child(UiText.of(base + ":outcome:detail", detail)
                        .withCssClass("wf-run-outcome-detail"));
        banner.withCssClass("wf-run-outcome wf-run-outcome--" + modifier);
        return banner;
    }
}
