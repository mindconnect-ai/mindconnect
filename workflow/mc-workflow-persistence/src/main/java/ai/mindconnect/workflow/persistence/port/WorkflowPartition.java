package ai.mindconnect.workflow.persistence.port;

/**
 * The partition the current call works in, such as its namespace. The repositories ask it on every
 * call instead of being built for one partition, so one repository serves all of them.
 */
@FunctionalInterface
public interface WorkflowPartition {

    /** The partition of the current call. Never blank. */
    String partition();

    /** Always the same partition: an embedding with one. */
    static WorkflowPartition fixed(String partition) {
        if (partition == null || partition.isBlank()) {
            throw new IllegalArgumentException("A fixed partition needs its name");
        }
        return () -> partition;
    }
}
