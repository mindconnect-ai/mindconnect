package ai.mindconnect.workflow.admin.run;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import ai.mindconnect.workflow.run.WorkflowRunner;

/**
 * Keeps the most recent runs so the run view can open a step's log, scope or
 * instance JSON after the response has been rendered. In memory, bounded and
 * lost on restart on purpose; it holds only {@link WorkflowRunner.RunReport}
 * values, never a live {@code StepInstance} that would pin its script engines.
 */
public class RunStore {

    /** Runs kept before the oldest is dropped. Roughly a session's worth. */
    private static final int MAX_RUNS = 50;

    private final Map<String, WorkflowRunner.RunReport> runs =
            new LinkedHashMap<>() {
                @Override
                protected boolean removeEldestEntry(
                        Map.Entry<String, WorkflowRunner.RunReport> eldest) {
                    return size() > MAX_RUNS;
                }
            };

    /** Stores {@code report} and returns the id the run view addresses it by. */
    public synchronized String put(WorkflowRunner.RunReport report) {
        String runId = UUID.randomUUID().toString();
        runs.put(runId, report);
        return runId;
    }

    /** Empty when the run has expired out of the store (or never existed). */
    public synchronized Optional<WorkflowRunner.RunReport> find(String runId) {
        return Optional.ofNullable(runs.get(runId));
    }
}
