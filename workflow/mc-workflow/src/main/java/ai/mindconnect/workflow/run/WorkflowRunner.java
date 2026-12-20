package ai.mindconnect.workflow.run;

import java.util.List;

import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;

/**
 * Runs a stored workflow for a host — a scheduled job, a quick action, the admin — and reports how it ended,
 * with each executed step as plain data, so the run can be rendered after it is over. A run that halts is
 * kept, so it can be resumed.
 *
 * <p>A host takes it from the runtime ({@code registry.get(WorkflowRunner.class)}): there it writes its runs to
 * the runtime's {@code WorkflowInstanceRepository}, and where the access plugin is installed it starts and
 * resumes a stored workflow only for whoever may use it.
 */
public interface WorkflowRunner {

    /** Runs the request's workflow to its end or its first halt; a failure is reported, not thrown. */
    RunReport run(WorkflowRunRequest request);

    /**
     * Resumes the halted run {@code snapshot} of the request's workflow, with the request's parameters and
     * listener; whom it was started for and whether it is kept come from the run, not the request. A failure is
     * reported, not thrown, and leaves the halted run as it was.
     */
    RunReport resume(WorkflowRunRequest request, WorkflowInstanceSnapshot snapshot);

    /** The run a kept instance describes, rendered like the run that produced it. */
    RunReport traceReport(WorkflowInstanceSnapshot snapshot);

    /**
     * One variable as the scope tree shows it.
     *
     * @param entries for a map or a collection, its members as their own
     *                snapshots, so the tree can nest them instead of printing
     *                one enormous line. Empty for scalars.
     */
    public record VarSnapshot(String name, String type, String value, List<VarSnapshot> entries) {

        public boolean hasEntries() {
            return entries != null && !entries.isEmpty();
        }
    }

    /**
     * A variable scope, shaped like the runtime type: a flattened map would
     * hide the level a variable lives on and any shadowing.
     *
     * @param parentScope {@code null} at the root (the workflow's own scope)
     */
    public record ScopeSnapshot(String name, List<VarSnapshot> variables, ScopeSnapshot parentScope) {}

    /** One log line emitted by a step. */
    public record LogLine(String level, String message) {}

    /**
     * One executed step, linked back to the source step by name.
     *
     * @param index        position in the run's flat list — how the UI addresses
     *                     this entry, since the same step can run many times
     *                     (once per for-each iteration)
     * @param ref          the step's name, when it is a step the editor can open;
     *                     null for the workflow itself and for blocks the engine
     *                     mints at runtime, which exist only in the run
     * @param children     what this step ran inside itself, in execution order
     * @param scope        the step's scope as it stood when the step finished
     * @param instanceJson the step instance's own state, without the runtime collaborators
     */
    public record RunEntry(int index, String ref, String type, String name, String state,
                           String result, String error, String assignedVar,
                           long startTime, long endTime, long durationInMs,
                           List<LogLine> logs, ScopeSnapshot scope, String instanceJson,
                           List<RunEntry> children) {}

    /** How a run ended; {@code HALTED} is a deliberate suspension, not a failure. */
    public enum Outcome { SUCCESS, HALTED, ERROR }

    /**
     * The outcome of a run plus the per-step trace.
     *
     * @param roots      the trace as a tree, nested as the steps ran
     * @param steps      the same entries, flattened in execution order; the UI
     *                   addresses an entry by its index in <em>this</em> list
     * @param scope      the workflow-level variables as the run left them
     * @param instanceId set only when the instance was written out
     */
    public record RunReport(Outcome outcome, String result, String error,
                            List<RunEntry> roots, List<RunEntry> steps, ScopeSnapshot scope,
                            String instanceId) {
        public boolean success() { return outcome == Outcome.SUCCESS; }
    }
}
