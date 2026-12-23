package ai.mindconnect.workflow.admin.ui;

/** Workflow admin UI: one executed leaf step of a live run as its progress panel shows it, running until it finishes or fails. */
final class LiveRunStepRow {

    final Object key;
    final String name;
    final String type;
    final long startMs = System.currentTimeMillis();
    String state = "running";
    long endMs;
    String error;

    LiveRunStepRow(Object key, String name, String type) {
        this.key = key;
        this.name = name;
        this.type = type;
    }
}
