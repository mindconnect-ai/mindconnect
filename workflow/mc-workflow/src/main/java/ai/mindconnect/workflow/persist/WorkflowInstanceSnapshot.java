package ai.mindconnect.workflow.persist;

import lombok.Data;

/**
 * One workflow run, in a form that survives a restart. The instance IS the run
 * record: it is written when a run halts (so it can be resumed) or is kept, and
 * it stays around after the run finished — same id, final status — so history
 * is one entity, not a snapshot plus a separate record pointing at it.
 *
 * @see FrameSnapshot for why the frames are the resume chain rather than the
 *      whole execution; the readable step-by-step history lives in
 *      {@code runTraceJson} instead
 */
@Data
public class WorkflowInstanceSnapshot {

    /**
     * Where this run stands. {@code HALTED} is the only status with a live
     * resume chain in {@link #root}; the other two are pure history. A null
     * status reads as {@code HALTED}.
     */
    public enum Status { HALTED, FINISHED, ERROR }

    /** Identifies this run; assigned by whoever stores it. */
    private String instanceId;

    private Status status;

    /** Epoch millis of the run's start — halts and resumes don't change it. */
    private long startedAt;

    /**
     * The run's step-by-step trace so far, as JSON; opaque to the engine, so the
     * full history travels with the instance across halts, resumes and restarts.
     * Null when none was recorded.
     */
    private String runTraceJson;

    /** The name of the workflow this instance is running, as its definition says it. */
    private String workflowName;

    /**
     * The id the workflow's definition is stored under; {@code null} for a run kept before runs said it,
     * which is taken to be of the workflow stored under its {@link #workflowName}.
     */
    private String workflowId;

    /** The user the run was started for, as the host handed it; {@code null} for nobody and for older runs. */
    private String startedBy;

    /**
     * The definition's shape when the run started; restore refuses a changed
     * shape, since the resume pointer is an index into the step list.
     */
    private String definitionFingerprint;

    /** Epoch millis of the last save; set by the caller — the engine has no clock of its own here. */
    private long suspendedAt;

    /** The resume chain. Only present while {@link #status} is {@code HALTED}. */
    private FrameSnapshot root;

    /** The id the run's workflow is stored under: {@link #workflowId}, or for an older run its name. */
    public String storedWorkflowId() {
        return workflowId != null ? workflowId : workflowName;
    }
}
