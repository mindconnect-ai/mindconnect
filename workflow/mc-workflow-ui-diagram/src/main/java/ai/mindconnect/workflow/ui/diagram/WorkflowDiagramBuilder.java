package ai.mindconnect.workflow.ui.diagram;

import ai.mindconnect.ui.ext.diagram.UiDiagram;
import ai.mindconnect.ui.ext.diagram.UiDiagramNode;
import ai.mindconnect.workflow.domain.AssignVariablesData;
import ai.mindconnect.workflow.domain.BlockData;
import ai.mindconnect.workflow.domain.CallWorkflowData;
import ai.mindconnect.workflow.domain.CodeData;
import ai.mindconnect.workflow.domain.ForEachData;
import ai.mindconnect.workflow.domain.HaltData;
import ai.mindconnect.workflow.domain.HttpCallData;
import ai.mindconnect.workflow.domain.IfData;
import ai.mindconnect.workflow.domain.JumpToData;
import ai.mindconnect.workflow.domain.StepData;
import ai.mindconnect.ui.ext.diagram.Position;
import ai.mindconnect.ui.ext.diagram.UiDiagramEdge;
import ai.mindconnect.workflow.domain.WorkflowData;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Converts a {@link WorkflowData} tree into a {@link UiDiagram} suitable for
 * the SVG renderer in {@code mc-semantic-ui-ext-diagram}, in a plain vertical
 * layout.
 *
 * <p>The builder mutates its input: blank step names are filled in so that
 * {@link UiDiagramNode#getStepRef()} is a unique handle; duplicate user names
 * raise {@link DuplicateStepNameException}. Pass a deep copy to avoid that.
 * Start, end, merge and branch markers are synthetic and must not be deletable.
 */
public class WorkflowDiagramBuilder {

    /**
     * Reserved stepRef of the start marker, so its drag position persists like a
     * real step's; the double-underscore prefix is reserved, so it cannot collide.
     */
    public static final String SYNTHETIC_START_REF = "__start__";
    public static final String SYNTHETIC_END_REF   = "__end__";
    /** Prefix for synthetic-but-draggable nodes whose position is persisted
     *  under a stable, computed stepRef. Branches use {@code __branch__:<path>}
     *  and the If's join uses {@code __merge__:<ifName>}. */
    public static final String SYNTHETIC_MERGE_PREFIX  = "__merge__:";
    public static final String SYNTHETIC_BRANCH_PREFIX = "__branch__:";

    /**
     * Mutates the workflow: blank step names get generated values.
     *
     * @throws DuplicateStepNameException if two user-supplied step names collide
     */
    public UiDiagram build(WorkflowData wf) {
        return build(wf, Map.of(), Map.of());
    }

    public UiDiagram build(WorkflowData wf, Map<String, Position> layoutOverrides) {
        return build(wf, layoutOverrides, Map.of());
    }

    /**
     * @param layoutOverrides  {@code stepRef → relative position}, replacing the
     *                         default position of each matching node
     * @param edgeWaypoints    {@code (sourceStepRef + "->" + targetStepRef) →
     *                         absolute waypoints}; keyed by step refs because
     *                         numeric edge ids change on every rebuild
     */
    public UiDiagram build(WorkflowData wf,
                           Map<String, Position> layoutOverrides,
                           Map<String, List<Position>> edgeWaypoints) {
        var diagram = new UiDiagram();
        diagram.setId(diagramIdFor(wf));
        diagram.setTitle(wf.getName());

        var ctx = new BuildContext(diagram);

        // Seeded from the existing names, else build → insert → build mints a
        // duplicate step_1 because the counter resets each build.
        var existingNames = new java.util.ArrayList<String>();
        collectStepNames(wf.getSteps(), existingNames);
        ctx.seedAutoSeqFrom(existingNames);

        var startNode = ctx.addSyntheticNode(WorkflowShapes::eventStart, "start");
        startNode.setStepRef(SYNTHETIC_START_REF);
        // Insert-after on __start__ means "before the first step".
        startNode.setCanDelete(false);
        ctx.advanceCursor(BuildContext.ROW_SPACING);

        UiDiagramNode tail = appendSteps(wf.getSteps(), startNode, ctx);

        var endNode = ctx.addSyntheticNode(WorkflowShapes::eventEnd, "end");
        endNode.setStepRef(SYNTHETIC_END_REF);
        endNode.setCanDelete(false);
        endNode.setCanInsertAfter(false);
        wireIncomingEdges(tail, endNode, ctx);

        // A jump target may be anywhere, so jumps are wired after every node exists.
        wireJumpToEdges(diagram, ctx);

        // An override is a position relative to the node's parent.
        if (!layoutOverrides.isEmpty()) {
            applyOverrides(diagram.getNodes(), layoutOverrides);
        }

        if (!edgeWaypoints.isEmpty()) {
            applyEdgeWaypoints(diagram, edgeWaypoints);
        }

        // After the overrides, so user drags can grow the canvas.
        double[] extent = new double[] { BuildContext.TRUNK_X + 200, ctx.cursorY() + 80 };
        for (UiDiagramNode n : diagram.getNodes()) {
            walkExtent(n, 0, 0, extent);
        }
        diagram.setWidth((int) Math.round(extent[0]));
        diagram.setHeight((int) Math.round(extent[1]));
        return diagram;
    }

    private void applyOverrides(List<UiDiagramNode> nodes, Map<String, Position> overrides) {
        if (nodes == null) return;
        for (UiDiagramNode n : nodes) {
            if (n.getStepRef() != null) {
                Position p = overrides.get(n.getStepRef());
                if (p != null) n.setPosition(p);
            }
            applyOverrides(n.getChildren(), overrides);
        }
    }

    /** Edge identity is the (sourceStepRef -> targetStepRef) pair, stable across builds. */
    private void applyEdgeWaypoints(UiDiagram diagram,
                                    Map<String, List<Position>> edgeWaypoints) {
        var stepRefById = new java.util.HashMap<String, String>();
        collectStepRefById(diagram.getNodes(), stepRefById);
        for (var edge : diagram.getEdges()) {
            String srcRef = stepRefById.get(edge.getSource());
            String dstRef = stepRefById.get(edge.getTarget());
            if (srcRef == null || dstRef == null) continue;
            var wps = edgeWaypoints.get(srcRef + "->" + dstRef);
            if (wps != null && !wps.isEmpty()) {
                edge.setWaypoints(wps);
            }
        }
    }

    private void collectStepRefById(List<UiDiagramNode> nodes, Map<String, String> out) {
        if (nodes == null) return;
        for (UiDiagramNode n : nodes) {
            if (n.getStepRef() != null) out.put(n.getId(), n.getStepRef());
            collectStepRefById(n.getChildren(), out);
        }
    }

    /**
     * Draws a structural edge from every jump to its target, resolved by
     * {@code stepRef} wherever it lives; unknown targets are skipped, the side
     * panel surfaces them.
     */
    private void wireJumpToEdges(UiDiagram diagram, BuildContext ctx) {
        var nodeByStepRef = new java.util.HashMap<String, UiDiagramNode>();
        collectStepRefNodes(diagram.getNodes(), nodeByStepRef);
        for (var entry : nodeByStepRef.entrySet()) {
            var srcNode = entry.getValue();
            var stepType = srcNode.getData() == null ? null : srcNode.getData().get("stepType");
            if (!"jumpto".equals(stepType)) continue;
            String target = srcNode.getData().get("jumpToTarget");
            if (target == null || target.isBlank()) continue;
            UiDiagramNode dst = nodeByStepRef.get(target);
            if (dst == null) continue;
            // Structural, so it can only be removed by changing the jump's target.
            ctx.addStructuralEdge(srcNode, dst, "jump");
        }
    }

    private void collectStepRefNodes(List<UiDiagramNode> nodes, Map<String, UiDiagramNode> out) {
        if (nodes == null) return;
        for (UiDiagramNode n : nodes) {
            if (n.getStepRef() != null) out.put(n.getStepRef(), n);
            collectStepRefNodes(n.getChildren(), out);
        }
    }

    private void walkExtent(UiDiagramNode n, double parentAbsX, double parentAbsY, double[] extent) {
        if (n.getPosition() == null) return;
        double absX = parentAbsX + n.getPosition().getX();
        double absY = parentAbsY + n.getPosition().getY();
        double w = n.getWidth()  != null ? n.getWidth()  : 200;
        double h = n.getHeight() != null ? n.getHeight() : 120;
        extent[0] = Math.max(extent[0], absX + w + 40);
        extent[1] = Math.max(extent[1], absY + h + 40);
        if (n.getChildren() != null) {
            for (UiDiagramNode c : n.getChildren()) {
                walkExtent(c, absX, absY, extent);
            }
        }
    }

    /** Returns the tail of the last step, or {@code prev} if the list is empty. */
    private UiDiagramNode appendSteps(List<StepData> steps, UiDiagramNode prev, BuildContext ctx) {
        UiDiagramNode current = prev;
        for (StepData step : steps) {
            current = appendStep(step, current, ctx);
        }
        return current;
    }

    /** Returns the tail node. */
    private UiDiagramNode appendStep(StepData step, UiDiagramNode prev, BuildContext ctx) {
        if (step instanceof IfData ifStep) {
            return appendIf(ifStep, prev, ctx);
        }
        if (step instanceof ForEachData fe) {
            return appendForEach(fe, prev, ctx);
        }
        if (step instanceof BlockData block) {
            return appendBlock(block, prev, ctx);
        }

        return appendLeafStep(step, prev, ctx);
    }

    private UiDiagramNode appendLeafStep(StepData step, UiDiagramNode prev, BuildContext ctx) {
        String name = ctx.reserveStepName(step.getName());
        step.setName(name);

        var node = ctx.addStepNode(shapeFor(step), labelFor(step, name), name, step.getType());
        ctx.advanceCursor(BuildContext.ROW_SPACING);

        // Stashed for wireJumpToEdges; empty when the jump has no target yet.
        if (step instanceof JumpToData jump) {
            node.put("jumpToTarget", jump.getJumpTo() == null ? "" : jump.getJumpTo());
        }

        wireIncomingEdges(prev, node, ctx);
        return node;
    }

    /** The context's pending incoming edges if it has any, otherwise a flow edge from {@code prev}. */
    private void wireIncomingEdges(UiDiagramNode prev, UiDiagramNode node, BuildContext ctx) {
        if (ctx.hasPendingIncoming()) {
            for (var p : ctx.takePendingIncoming()) {
                if (p.label() != null) {
                    ctx.addStructuralEdge(p.from(), node, p.label());
                } else {
                    ctx.addFlowEdge(p.from(), node);
                }
            }
        } else if (prev != null) {
            // prev is null on the first step of a container body, whose own
            // incoming edge already says how we got here.
            ctx.addFlowEdge(prev, node);
        }
    }

    /**
     * BPMN-style: a decision diamond, the branches as containers fanning out
     * around the trunk, and a synthetic merge that gathers them back; the merge
     * has no StepData, so it cannot be renamed or deleted.
     */
    private UiDiagramNode appendIf(IfData step, UiDiagramNode prev, BuildContext ctx) {
        String name = ctx.reserveStepName(step.getName());
        step.setName(name);

        var decision = ctx.addStepNode(WorkflowShapes::decision, labelFor(step, name),
            name, step.getType());
        // Insert-after lives on the merge: "after the diamond, before the branches" makes no sense.
        decision.setCanInsertAfter(false);
        ctx.advanceCursor(BuildContext.ROW_SPACING);
        wireIncomingEdges(prev, decision, ctx);

        var branchContainers = new ArrayList<UiDiagramNode>();
        double branchStartY = ctx.cursorY();
        double maxBranchBottom = branchStartY;

        final double BRANCH_SPACING = 280;
        final double FIRST_BRANCH_OFFSET = -BRANCH_SPACING / 2;

        var conditions = step.getConditions();
        int branchIndex = 0;
        if (conditions != null) {
            for (IfData.Condition cond : conditions) {
                ctx.setCursorY(branchStartY);
                double xOffset = FIRST_BRANCH_OFFSET + branchIndex * BRANCH_SPACING;
                String containerPath = "if:" + name + ":then:" + branchIndex;
                UiDiagramNode branch = layoutBranchContainer(
                    cond.getThenBlock(), decision, cond.getCondition(), xOffset,
                    containerPath, ctx);
                branchContainers.add(branch);
                maxBranchBottom = Math.max(maxBranchBottom, ctx.cursorY());
                branchIndex++;
            }
        }
        boolean hasElse = step.getElseBlock() != null;
        if (hasElse) {
            ctx.setCursorY(branchStartY);
            double xOffset = FIRST_BRANCH_OFFSET + branchIndex * BRANCH_SPACING;
            UiDiagramNode elseBranch = layoutBranchContainer(
                step.getElseBlock(), decision, "else", xOffset,
                "if:" + name + ":else", ctx);
            branchContainers.add(elseBranch);
            maxBranchBottom = Math.max(maxBranchBottom, ctx.cursorY());
        }

        ctx.setCursorY(maxBranchBottom);
        var merge = ctx.addSyntheticNode(WorkflowShapes::merge, null);
        // A reserved stepRef keeps its dragged position; its insert-after means
        // "after the whole If", which the host maps to the If's own name.
        merge.setStepRef(SYNTHETIC_MERGE_PREFIX + name);
        merge.setCanSelect(false);
        merge.setCanDelete(false);
        ctx.advanceCursor(BuildContext.ROW_SPACING);

        if (branchContainers.isEmpty()) {
            // An If with no branches still stays wired.
            ctx.addFlowEdge(decision, merge);
        } else {
            for (UiDiagramNode container : branchContainers) {
                ctx.addFlowEdge(container, merge);
            }
            // Without an else block, an "else" edge shows what happens when
            // nothing fires, routed around the branches by default.
            if (!hasElse) {
                var elseEdge = ctx.addStructuralEdge(decision, merge, "else");
                applyElseRoute(elseEdge, decision, merge, branchContainers);
            }
        }

        return merge;
    }

    /**
     * Two waypoints route the {@code else} edge around the branch containers.
     * Waypoints live in the owner container's frame, and all these nodes are
     * siblings, so their own positions need no translation.
     */
    private void applyElseRoute(UiDiagramEdge edge,
                                UiDiagramNode decision,
                                UiDiagramNode merge,
                                java.util.List<UiDiagramNode> branchContainers) {
        if (decision.getPosition() == null || merge.getPosition() == null) return;
        final double GUTTER = 30;
        double decX = decision.getPosition().getX();
        double decY = decision.getPosition().getY();
        double mergeY = merge.getPosition().getY();
        double decW = decision.getWidth()  != null ? decision.getWidth()  : 80;
        double decH = decision.getHeight() != null ? decision.getHeight() : 80;
        double mergeH = merge.getHeight() != null ? merge.getHeight() : 80;
        double rightEdge = decX + decW;
        for (UiDiagramNode b : branchContainers) {
            if (b.getPosition() == null) continue;
            double bw = b.getWidth() != null ? b.getWidth() : 200;
            double bRight = b.getPosition().getX() + bw;
            if (bRight > rightEdge) rightEdge = bRight;
        }
        double routeX = rightEdge + GUTTER;
        double decisionMidY = decY + decH / 2.0;
        double mergeMidY = mergeY + mergeH / 2.0;
        edge.setWaypoints(java.util.List.of(
            Position.of(routeX, decisionMidY),
            Position.of(routeX, mergeMidY)
        ));
    }

    /** Empty branches still get a container, so the branch label stays visible. */
    private UiDiagramNode layoutBranchContainer(BlockData block, UiDiagramNode decision,
                                                String edgeLabel, double xOffset,
                                                String containerPath, BuildContext ctx) {
        UiDiagramNode container = ctx.runInContainerAt(
            WorkflowShapes::branchContainer,
            edgeLabel,
            null, null,
            xOffset,
            () -> {
                if (block == null || block.getSteps() == null) return;
                UiDiagramNode tail = null;
                for (StepData child : block.getSteps()) {
                    tail = appendStep(child, tail, ctx);
                }
            });

        // So the editor can post inserts into the right nested list.
        container.put("containerPath", containerPath);

        // Draggable like the merge, but not a step; insert-after lives on the merge.
        container.setStepRef(SYNTHETIC_BRANCH_PREFIX + containerPath);
        container.setCanSelect(false);
        container.setCanDelete(false);
        container.setCanInsertAfter(false);

        ctx.addStructuralEdge(decision, container, edgeLabel);
        return container;
    }

    /** Parallel and sequential loops render the same: {@code parallel} is runtime semantics only. */
    private UiDiagramNode appendForEach(ForEachData step, UiDiagramNode prev, BuildContext ctx) {
        String name = ctx.reserveStepName(step.getName());
        step.setName(name);
        UiDiagramNode loop = layoutLoopContainer(step, name, ctx);
        wireIncomingEdges(prev, loop, ctx);
        return loop;
    }

    private UiDiagramNode layoutLoopContainer(ForEachData step, String name, BuildContext ctx) {
        UiDiagramNode loop = ctx.runInContainer(
            WorkflowShapes::loopContainer,
            labelFor(step, name),
            name, step.getType(),
            () -> {
                if (step.getSteps() == null) return;
                UiDiagramNode tail = null;
                for (StepData child : step.getSteps()) {
                    tail = appendStep(child, tail, ctx);
                }
            });
        loop.put("containerPath", "foreach:" + name);
        return loop;
    }

    private UiDiagramNode appendBlock(BlockData step, UiDiagramNode prev, BuildContext ctx) {
        String name = ctx.reserveStepName(step.getName());
        step.setName(name);

        UiDiagramNode block = ctx.runInContainer(
            WorkflowShapes::blockContainer,
            labelFor(step, name),
            name, step.getType(),
            () -> {
                if (step.getSteps() == null) return;
                UiDiagramNode tail = null;
                for (StepData child : step.getSteps()) {
                    tail = appendStep(child, tail, ctx);
                }
            });
        block.put("containerPath", "block:" + name);
        wireIncomingEdges(prev, block, ctx);
        return block;
    }

    /** A decorator rather than a string keeps the decoration atomic; {@code BuildContext} knows no workflow domain. */
    private Consumer<UiDiagramNode> shapeFor(StepData step) {
        if (step instanceof CallWorkflowData)    return WorkflowShapes::call;
        if (step instanceof IfData)              return WorkflowShapes::decision;
        if (step instanceof ForEachData)         return WorkflowShapes::subprocess;
        if (step instanceof BlockData)           return WorkflowShapes::subprocess;
        if (step instanceof HaltData)            return WorkflowShapes::eventEnd;
        if (step instanceof JumpToData)          return WorkflowShapes::action;
        if (step instanceof HttpCallData)        return WorkflowShapes::action;
        if (step instanceof CodeData)            return WorkflowShapes::action;
        if (step instanceof AssignVariablesData) return WorkflowShapes::action;
        return WorkflowShapes::action;
    }

    /** {@code "<name> : <type>"}, plus a detail line when the type has one worth showing. */
    private String labelFor(StepData step, String name) {
        String header = name + " : " + step.getType();
        if (step instanceof HttpCallData http && http.getUrl() != null && !http.getUrl().isBlank()) {
            return header + "\n" + http.getMethod() + " " + truncate(http.getUrl(), 40);
        }
        if (step instanceof CallWorkflowData call && call.getWorkflow() != null) {
            return header + "\n→ " + call.getWorkflow();
        }
        if (step instanceof CodeData code && code.getLanguage() != null) {
            return header + "\n[" + code.getLanguage() + "]";
        }
        return header;
    }

    private String truncate(String s, int max) {
        if (s == null || s.length() <= max) return s;
        return s.substring(0, max - 1) + "…";
    }

    private String diagramIdFor(WorkflowData wf) {
        if (wf.getUid() != null && !wf.getUid().isBlank()) {
            return "wf-" + wf.getUid();
        }
        if (wf.getName() != null && !wf.getName().isBlank()) {
            return "wf-" + wf.getName();
        }
        return "wf-diagram";
    }

    private void collectStepNames(List<StepData> steps, List<String> out) {
        if (steps == null) return;
        for (StepData s : steps) {
            if (s.getName() != null) out.add(s.getName());
            if (s instanceof IfData ifData) {
                if (ifData.getConditions() != null) {
                    for (IfData.Condition c : ifData.getConditions()) {
                        if (c.getThenBlock() != null) {
                            collectStepNames(c.getThenBlock().getSteps(), out);
                        }
                    }
                }
                if (ifData.getElseBlock() != null) {
                    collectStepNames(ifData.getElseBlock().getSteps(), out);
                }
            } else if (s instanceof ForEachData fe) {
                collectStepNames(fe.getSteps(), out);
            } else if (s instanceof BlockData block) {
                collectStepNames(block.getSteps(), out);
            }
        }
    }
}
