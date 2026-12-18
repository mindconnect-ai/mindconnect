package ai.mindconnect.workflow.persistence.file;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.persist.FrameSnapshot;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.util.Map;

/**
 * Reads and writes a {@link WorkflowInstanceSnapshot} as JSON. Only
 * JSON-representable variables survive a suspension (a POJO comes back as a
 * map); one that cannot be written is reported by name at save time, not on resume.
 */
public class SnapshotSerializer {

    private final ObjectMapper mapper;

    /** @param json the host's mapper factory, so a snapshot's JSON knows the host's modules */
    public SnapshotSerializer(JsonMapperFactory json) {
        this.mapper = json.create();
        this.mapper.enable(SerializationFeature.INDENT_OUTPUT);
    }

    public String toJson(WorkflowInstanceSnapshot snapshot) {
        checkWritable(snapshot.getRoot(), snapshot.getWorkflowName());
        try {
            return mapper.writeValueAsString(snapshot);
        } catch (Exception ex) {
            throw new UnwritableSnapshotException(
                    "Cannot write the suspended instance of '" + snapshot.getWorkflowName()
                    + "': " + ex.getMessage(), ex);
        }
    }

    public WorkflowInstanceSnapshot fromJson(String json) {
        try {
            return mapper.readValue(json, WorkflowInstanceSnapshot.class);
        } catch (Exception ex) {
            throw new UnwritableSnapshotException(
                    "Cannot read a suspended instance: " + ex.getMessage(), ex);
        }
    }

    /** Names the variable that cannot be written, instead of Jackson's message about the value's class. */
    private void checkWritable(FrameSnapshot frame, String workflowName) {
        if (frame == null) return;
        for (Map.Entry<String, Object> variable : frame.getVariables().entrySet()) {
            try {
                mapper.writeValueAsString(variable.getValue());
            } catch (Exception ex) {
                Object value = variable.getValue();
                throw new UnwritableSnapshotException(
                        "Workflow '" + workflowName + "' cannot be suspended: the variable '"
                        + variable.getKey() + "' in scope '" + frame.getStepName() + "' holds a "
                        + (value == null ? "null" : value.getClass().getName())
                        + ", which cannot be written to JSON. Only values that survive a JSON "
                        + "round trip can outlive a suspension.", ex);
            }
        }
        checkWritable(frame.getHaltedChild(), workflowName);
    }

    /** A snapshot could not be written, or read back. */
    public static class UnwritableSnapshotException extends RuntimeException {
        public UnwritableSnapshotException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
