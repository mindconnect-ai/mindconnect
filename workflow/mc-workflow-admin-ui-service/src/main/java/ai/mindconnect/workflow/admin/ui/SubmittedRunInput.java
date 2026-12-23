package ai.mindconnect.workflow.admin.ui;

import java.util.Map;

/** Workflow admin UI: what a submitted run form asks for: the declared parameters' values in their types, and whether the run is kept. */
record SubmittedRunInput(Map<String, Object> typedValues, boolean persist) {
}
