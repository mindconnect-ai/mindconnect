package ai.mindconnect.workflow.ui.diagram;

/**
 * Two user-named steps share a name, so {@code UiDiagramNode.stepRef} could not
 * reference the step stably.
 */
public class DuplicateStepNameException extends RuntimeException {

    public DuplicateStepNameException(String name) {
        super("Duplicate step name '" + name + "' — step names must be unique within a workflow "
            + "so the diagram can use them as stable references.");
    }
}
