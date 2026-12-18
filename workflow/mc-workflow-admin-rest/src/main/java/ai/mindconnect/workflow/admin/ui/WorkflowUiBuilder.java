package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiIcon;
import ai.mindconnect.ui.model.UiMenuButton;
import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.workflow.domain.BlockData;
import ai.mindconnect.workflow.domain.CallWorkflowData;
import ai.mindconnect.workflow.domain.CodeData;
import ai.mindconnect.workflow.domain.ForEachData;
import ai.mindconnect.workflow.domain.HttpCallData;
import ai.mindconnect.workflow.domain.IfData;
import ai.mindconnect.workflow.domain.JumpToData;
import ai.mindconnect.workflow.domain.StepContainerData;
import ai.mindconnect.workflow.domain.StepData;
import ai.mindconnect.workflow.domain.WorkflowData;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Renders a {@link WorkflowData} tree into nested semantic-ui stacks, read-only.
 *
 * <p>Every action carries the step's name, not its position, so a button in an
 * open dialog or a second tab keeps pointing at the step the user meant after
 * something above it moved ({@link ai.mindconnect.workflow.edit.StepNames}).
 */
public class WorkflowUiBuilder {

    /** The pseudo-container standing for the workflow's own top-level list. */
    public static final String ROOT = "root";

    private final String wfId;

    public WorkflowUiBuilder(String wfId) {
        this.wfId = wfId;
    }

    /** A stable id for a step's card (e.g. {@code "step:demo:greet"}). */
    public static String stepId(String wfId, String stepRef) {
        return "step:" + wfId + ":" + stepRef;
    }

    /** Renders the whole workflow body as one joined list of step rows. */
    public UiNode render(WorkflowData wf) {
        UiStack body = UiStack.of("wf-body:" + wfId);
        body.withCssClass("wf-body");
        renderSteps(body, wf.getSteps());
        // Every row inserts below itself via its own "+", so only an empty
        // workflow needs a standing control.
        if (wf.getSteps() == null || wf.getSteps().isEmpty()) {
            body.child(addStepControl(ROOT));
        }
        return body;
    }

    private void renderSteps(UiStack parent, List<StepData> steps) {
        if (steps == null) return;
        for (StepData step : steps) {
            parent.child(renderStep(step));
        }
    }

    private UiNode renderStep(StepData step) {
        String ref = step.getName();
        String id = stepId(wfId, ref);

        // The row shows what a step is; everything you can do to it waits behind one menu.
        UiMenuButton menu = UiMenuButton.of(id + ":menu");
        menu.icon("more");
        menu.item(UiMenuItem.of(id + ":details", "Details").icon("show")
                .onClick(UiTrigger.api("GET", stepUrl(ref, ""))));
        menu.item(UiMenuItem.of(id + ":edit", "Edit").icon("edit")
                .onClick(UiTrigger.api("GET", stepUrl(ref, "edit"))));
        menu.item(UiMenuItem.of(id + ":delete", "Delete").icon("delete")
                .confirm("Delete this step?")
                .onClick(UiTrigger.api("POST", stepUrl(ref, "delete"))));

        UiStack row = UiStack.of(id)
                .direction(UiStack.Direction.HORIZONTAL).gap(10)
                .child(UiIcon.of(id + ":icon", iconFor(step.getType()))
                        .withCssClass("wf-step-icon"))
                .child(UiText.of(id + ":type", step.getType()).withCssClass("wf-step-type"))
                .child(UiText.of(id + ":name", ref).withCssClass("wf-step-name"))
                // Inserts below this row, in the same list.
                .child(UiAction.icon(id + ":add", "Add step below").icon("add")
                        .onClick(UiTrigger.api("GET",
                                url("/" + wfId + "/add/" + enc("after:" + ref)))));
        String detail = detailFor(step);
        if (detail != null && !detail.isBlank()) {
            row.child(UiText.of(id + ":detail", detail).withCssClass("wf-step-detail"));
        }
        // Where the result lands: the wiring between steps, visible in the list.
        String var = step.getAssignResultToVar();
        if (var != null && !var.isBlank()) {
            row.child(UiText.of(id + ":var", "→ " + var).withCssClass("wf-step-var"));
        }
        row.child(menu);
        row.withCssClass("wf-step");

        UiNode nested = renderNested(step, ref);
        if (nested == null) {
            return row;
        }
        UiStack group = UiStack.of(id + ":group").child(row).child(nested);
        group.withCssClass("wf-step-group");
        return group;
    }

    private UiNode renderNested(StepData step, String ref) {
        if (step instanceof IfData ifData) {
            return renderIf(ifData, ref);
        }
        if (step instanceof StepContainerData container) { // block, for-each
            String kind = step instanceof BlockData ? "block" : "foreach";
            UiStack inner = indent(ref);
            renderSteps(inner, container.getSteps());
            // A container with rows is filled through their "+"; an empty one
            // has nothing to hover, so it keeps a control of its own.
            if (container.getSteps() == null || container.getSteps().isEmpty()) {
                inner.child(addStepControl(kind + ":" + ref));
            }
            return inner;
        }
        return null;
    }

    /**
     * Each empty branch keeps its own "add step" control, so an if whose branches
     * are still empty is editable rather than a dead card.
     */
    private UiNode renderIf(IfData ifData, String ref) {
        // No guide line of its own: each branch stack below already draws one.
        UiStack branchStack = UiStack.of("indent:" + wfId + ":" + ref);
        branchStack.withCssClass("wf-branches");
        String id = stepId(wfId, ref);

        IfData.Condition[] conditions = ifData.getConditions();
        if (conditions != null) {
            for (int c = 0; c < conditions.length; c++) {
                IfData.Condition cond = conditions[c];
                String label = "if " + (cond.getCondition() == null ? "" : cond.getCondition());
                branchStack.child(UiText.of(id + ":cond" + c, label).withCssClass("wf-branch-label"));

                UiStack thenStack = indent(ref + ":then" + c);
                BlockData then = cond.getThenBlock();
                if (then != null) {
                    renderSteps(thenStack, then.getSteps());
                }
                if (then == null || then.getSteps() == null || then.getSteps().isEmpty()) {
                    thenStack.child(addStepControl("if:" + ref + ":then:" + c));
                }
                branchStack.child(thenStack);
            }
        }

        branchStack.child(UiText.of(id + ":elseLabel", "else").withCssClass("wf-branch-label"));
        UiStack elseStack = indent(ref + ":else");
        BlockData elseBlock = ifData.getElseBlock();
        if (elseBlock != null) {
            renderSteps(elseStack, elseBlock.getSteps());
        }
        if (elseBlock == null || elseBlock.getSteps() == null || elseBlock.getSteps().isEmpty()) {
            elseStack.child(addStepControl("if:" + ref + ":else"));
        }
        branchStack.child(elseStack);

        return branchStack;
    }

    /** Types register openly, so unknown kinds get a neutral box rather than nothing. */
    static String iconFor(String type) {
        return switch (type) {
            case "assignvariables" -> "variable";
            case "block" -> "brackets";
            case "callworkflow" -> "workflow";
            case "code" -> "code";
            case "foreach" -> "repeat";
            case "halt" -> "circle-pause";
            case "httpcall" -> "globe";
            case "if" -> "split";
            case "jumpto" -> "corner-down-right";
            case "formstep" -> "form";
            // Registered by the agent modules; matched by type string so this
            // module needs no dependency on them.
            case "toolcall" -> "wrench";
            case "agentcall" -> "bot";
            default -> "box";
        };
    }

    /**
     * The one detail that tells this step apart from another of its kind, so the
     * list answers "what does it do" without a dialog. Null when there is none.
     */
    private static String detailFor(StepData step) {
        if (step instanceof ForEachData fe) {
            if (fe.getLoopOver() == null || fe.getLoopOver().isBlank()) return null;
            String item = fe.getRunVar() == null || fe.getRunVar().isBlank() ? "item" : fe.getRunVar();
            return item + " in " + fe.getLoopOver();
        }
        if (step instanceof CodeData code) {
            return code.getLanguage();
        }
        if (step instanceof HttpCallData http) {
            return http.getMethod() + " " + (http.getUrl() == null ? "" : http.getUrl());
        }
        if (step instanceof CallWorkflowData call) {
            return call.getWorkflow();
        }
        if (step instanceof JumpToData jump) {
            return "to " + jump.getJumpTo();
        }
        return null;
    }

    /** {@code containerPath} is {@link #ROOT} or the mutator's container DSL. */
    private UiNode addStepControl(String containerPath) {
        // Secondary, not primary: this affordance repeats once per container.
        return UiAction.secondary("add:" + wfId + ":" + containerPath, "+ Add step")
                .onClick(UiTrigger.api("GET", url("/" + wfId + "/add/" + enc(containerPath))));
    }

    private UiStack indent(String key) {
        UiStack box = UiStack.of("indent:" + wfId + ":" + key);
        box.withCssClass("wf-nested");
        return box;
    }

    private String stepUrl(String stepRef, String op) {
        String base = "/" + wfId + "/step/" + enc(stepRef);
        return url(op.isEmpty() ? base : base + "/" + op);
    }

    /** Step names are user-typed: a space or an umlaut must not break the URL. */
    private static String enc(String segment) {
        return UriUtils.encodePathSegment(segment, StandardCharsets.UTF_8);
    }

    private static String url(String suffix) {
        return "/workflow-admin" + suffix;
    }
}
