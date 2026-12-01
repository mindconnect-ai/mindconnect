package ai.mindconnect.workflow.ui.diagram;

import ai.mindconnect.ui.ext.diagram.Position;
import ai.mindconnect.ui.ext.diagram.UiDiagram;
import ai.mindconnect.ui.ext.diagram.UiDiagramEdge;
import ai.mindconnect.ui.ext.diagram.UiDiagramNode;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Mutable state threaded through the recursive build: id counters, the
 * duplicate-name guard and the stack of containers new children hang under, so
 * the builder stays focused on dispatch. Layout is a vertical stack per container.
 */
class BuildContext {

    /** Top-level trunk column. Containers reset their own internal cursor. */
    static final double TRUNK_X = 240;

    /** Vertical gap between consecutive steps in the same column. */
    static final double ROW_SPACING = 100;

    /** Padding kept around children inside a container, on every side. */
    static final double CONTAINER_PADDING = 24;

    /** Extra top space inside a container for its own label / title. */
    static final double CONTAINER_LABEL_GUTTER = 20;

    /** One container on the stack, in that container's local coordinates. */
    private static final class Frame {
        /** {@code null} means top-level (diagram.nodes). */
        final UiDiagramNode container;
        final double trunkX;
        double cursorY;
        Frame(UiDiagramNode container, double trunkX, double cursorY) {
            this.container = container;
            this.trunkX = trunkX;
            this.cursorY = cursorY;
        }
    }

    private final UiDiagram diagram;
    private final Set<String> seenStepNames = new HashSet<>();
    private final Deque<Frame> frames = new ArrayDeque<>();
    /** nodeId -> parentNodeId; null = top-level. */
    private final java.util.Map<String, String> parentOf = new java.util.HashMap<>();
    private int nodeIdSeq = 0;
    private int edgeIdSeq = 0;
    private int autoStepSeq = 0;
    /** Extra tails for the next leaf step's head; consumed by that append. */
    private final java.util.List<PendingEdge> extraIncomingEdges = new java.util.ArrayList<>();

    /** One pending incoming edge: from a tail, optionally labelled. */
    record PendingEdge(UiDiagramNode from, String label) {}

    BuildContext(UiDiagram diagram) {
        this.diagram = diagram;
        frames.push(new Frame(null, TRUNK_X, 40));
    }

    UiDiagram diagram() {
        return diagram;
    }

    String nextNodeId() {
        return "n" + (++nodeIdSeq);
    }

    String nextEdgeId() {
        return "e" + (++edgeIdSeq);
    }

    /**
     * Returns a non-blank name unique in the workflow, minting step_N above any
     * existing step_N; throws on a user duplicate.
     */
    String reserveStepName(String existing) {
        if (existing != null && !existing.isBlank()) {
            if (!seenStepNames.add(existing)) {
                throw new DuplicateStepNameException(existing);
            }
            bumpAutoSeqToMatch(existing);
            return existing;
        }
        String name;
        do {
            name = "step_" + (++autoStepSeq);
        } while (!seenStepNames.add(name));
        return name;
    }

    /** Moves the step_N counter past {@code name}; only ever forward. */
    private void bumpAutoSeqToMatch(String name) {
        if (!name.startsWith("step_")) return;
        try {
            int n = Integer.parseInt(name.substring("step_".length()));
            if (n > autoStepSeq) autoStepSeq = n;
        } catch (NumberFormatException ignored) {
            // step_foo and the like — not part of the auto-name space.
        }
    }

    /**
     * Raises the step_N watermark without claiming the names, so
     * {@link #reserveStepName} still detects user duplicates.
     */
    void seedAutoSeqFrom(java.util.Collection<String> existingNames) {
        for (String n : existingNames) {
            if (n != null && !n.isBlank()) {
                bumpAutoSeqToMatch(n);
            }
        }
    }

    double cursorY() {
        return frames.peek().cursorY;
    }

    void advanceCursor(double dy) {
        frames.peek().cursorY += dy;
    }

    /** For parallel branches that start at the same vertical position. */
    void setCursorY(double y) {
        frames.peek().cursorY = y;
    }

    double trunkX() {
        return frames.peek().trunkX;
    }

    /** The active frame's offset from the diagram's absolute origin, for routes that want absolute coordinates. */
    double[] activeFrameAbsoluteOrigin() {
        double ax = 0, ay = 0;
        // Each container's position is relative to its parent, so the whole stack is summed.
        var stack = new java.util.ArrayList<>(frames);
        java.util.Collections.reverse(stack);  // bottom (root) first
        for (Frame f : stack) {
            if (f.container == null) continue;
            var p = f.container.getPosition();
            if (p == null) continue;
            ax += p.getX();
            ay += p.getY();
        }
        return new double[] { ax, ay };
    }

    /** A node with no backing step, at the active frame's trunk column in the container's local frame. */
    UiDiagramNode addSyntheticNode(Consumer<UiDiagramNode> shapeDecorator, String label) {
        var n = new UiDiagramNode();
        n.setId(nextNodeId());
        n.setLabel(label);
        n.setSynthetic(true);
        n.setPosition(Position.of(trunkX(), cursorY()));
        shapeDecorator.accept(n);
        attach(n);
        return n;
    }

    /** As {@link #addSyntheticNode} but for a step-backed node (carries stepRef). */
    UiDiagramNode addStepNode(Consumer<UiDiagramNode> shapeDecorator,
                              String label, String stepRef, String stepType) {
        var n = new UiDiagramNode();
        n.setId(nextNodeId());
        n.setLabel(label);
        n.setStepRef(stepRef);
        n.put("stepType", stepType);
        n.setPosition(Position.of(trunkX(), cursorY()));
        shapeDecorator.accept(n);
        attach(n);
        return n;
    }

    /** Edges, unlike nodes, always live at top level, so they can cross container boundaries. */
    private void attach(UiDiagramNode n) {
        Frame frame = frames.peek();
        if (frame.container == null) {
            diagram.addNode(n);
            parentOf.put(n.getId(), null);
        } else {
            frame.container.addChild(n);
            parentOf.put(n.getId(), frame.container.getId());
        }
    }

    UiDiagramEdge addFlowEdge(UiDiagramNode from, UiDiagramNode to) {
        var e = UiDiagramEdge.flow(nextEdgeId(), from.getId(), to.getId());
        e.setOwnerNodeId(lcaOf(from.getId(), to.getId()));
        diagram.addEdge(e);
        return e;
    }

    UiDiagramEdge addStructuralEdge(UiDiagramNode from, UiDiagramNode to, String label) {
        var e = UiDiagramEdge.structural(nextEdgeId(), from.getId(), to.getId(), label);
        e.setOwnerNodeId(lcaOf(from.getId(), to.getId()));
        diagram.addEdge(e);
        return e;
    }

    /** The container that owns an edge between {@code a} and {@code b}; {@code null} is the diagram itself. */
    private String lcaOf(String a, String b) {
        var ancestorsOfA = new java.util.HashSet<String>();
        String cur = a;
        while (cur != null) { ancestorsOfA.add(cur); cur = parentOf.get(cur); }
        ancestorsOfA.add(null);    // top-level sentinel
        cur = b;
        while (cur != null) {
            if (ancestorsOfA.contains(cur)) {
                return cur;
            }
            cur = parentOf.get(cur);
        }
        return null;   // both ended up at top-level
    }

    /** An extra incoming edge for the <em>next</em> step appended on this trunk. */
    void queueIncomingEdge(UiDiagramNode from, String label) {
        extraIncomingEdges.add(new PendingEdge(from, label));
    }

    java.util.List<PendingEdge> takePendingIncoming() {
        if (extraIncomingEdges.isEmpty()) return java.util.List.of();
        var snapshot = new java.util.ArrayList<>(extraIncomingEdges);
        extraIncomingEdges.clear();
        return snapshot;
    }

    boolean hasPendingIncoming() {
        return !extraIncomingEdges.isEmpty();
    }

    /**
     * Runs {@code body} with a new container on the frame stack, so the nodes it
     * adds become the container's children, then sizes the container to them.
     */
    UiDiagramNode runInContainer(Consumer<UiDiagramNode> shapeDecorator,
                                 String label,
                                 String stepRef,
                                 String stepType,
                                 Runnable body) {
        return runInContainerAt(shapeDecorator, label, stepRef, stepType, 0, body);
    }

    /** Offset horizontally from the trunk, for side-by-side If branches. */
    UiDiagramNode runInContainerAt(Consumer<UiDiagramNode> shapeDecorator,
                                   String label,
                                   String stepRef,
                                   String stepType,
                                   double xOffset,
                                   Runnable body) {
        double containerX = trunkX() + xOffset;
        double containerY = cursorY();

        var container = new UiDiagramNode();
        container.setId(nextNodeId());
        container.setLabel(label);
        container.setPosition(Position.of(containerX, containerY));
        if (stepRef == null) {
            container.setSynthetic(true);
        } else {
            container.setStepRef(stepRef);
            container.put("stepType", stepType);
        }
        shapeDecorator.accept(container);
        attach(container);

        // Children's positions are relative to the container's top-left.
        frames.push(new Frame(container, CONTAINER_PADDING, CONTAINER_LABEL_GUTTER + CONTAINER_PADDING));
        body.run();
        Frame inner = frames.pop();

        // A child past the padding on the negative side (a nested If's left
        // branch) grows the container that way: container and children shift
        // by opposite deltas, so nothing moves on screen.
        double minLeft = CONTAINER_PADDING, minTop = CONTAINER_LABEL_GUTTER + CONTAINER_PADDING;
        if (container.getChildren() != null) {
            for (UiDiagramNode child : container.getChildren()) {
                if (child.getPosition() == null) continue;
                minLeft = Math.min(minLeft, child.getPosition().getX());
                minTop  = Math.min(minTop,  child.getPosition().getY());
            }
        }
        double shiftX = CONTAINER_PADDING - minLeft;
        double shiftY = (CONTAINER_LABEL_GUTTER + CONTAINER_PADDING) - minTop;
        if (shiftX > 0 || shiftY > 0) {
            container.setPosition(Position.of(
                container.getPosition().getX() - shiftX,
                container.getPosition().getY() - shiftY));
            if (container.getChildren() != null) {
                for (UiDiagramNode child : container.getChildren()) {
                    if (child.getPosition() == null) continue;
                    child.setPosition(Position.of(
                        child.getPosition().getX() + shiftX,
                        child.getPosition().getY() + shiftY));
                }
            }
            // Waypoints of edges this container owns are in its local frame and shift too.
            String containerId = container.getId();
            for (UiDiagramEdge edge : diagram.getEdges()) {
                if (!containerId.equals(edge.getOwnerNodeId())) continue;
                if (edge.getWaypoints() == null) continue;
                for (Position wp : edge.getWaypoints()) {
                    wp.setX(wp.getX() + shiftX);
                    wp.setY(wp.getY() + shiftY);
                }
            }
        }

        double maxRight = CONTAINER_PADDING + 160;   // sensible minimum
        double maxBottom = CONTAINER_LABEL_GUTTER + CONTAINER_PADDING + 40;
        if (container.getChildren() != null) {
            for (UiDiagramNode child : container.getChildren()) {
                if (child.getPosition() == null) continue;
                double cw = child.getWidth()  != null ? child.getWidth()  : 160;
                double ch = child.getHeight() != null ? child.getHeight() : ROW_SPACING - 20;
                maxRight  = Math.max(maxRight, child.getPosition().getX() + cw);
                maxBottom = Math.max(maxBottom, child.getPosition().getY() + ch);
            }
        }
        container.setWidth((int)  Math.round(maxRight + CONTAINER_PADDING));
        container.setHeight((int) Math.round(maxBottom + CONTAINER_PADDING));

        advanceCursor(container.getHeight() + 20);

        return container;
    }
}
