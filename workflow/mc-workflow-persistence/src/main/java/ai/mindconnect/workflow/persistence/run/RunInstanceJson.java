package ai.mindconnect.workflow.persistence.run;

import ai.mindconnect.workflow.execution.StepExecutionInfo;
import ai.mindconnect.workflow.execution.StepInstance;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Renders a {@link StepInstance} as JSON for the run view: an explicit snapshot
 * of definition and produced state, because the runtime collaborators it
 * borrowed cannot be written to JSON at all.
 */
public final class RunInstanceJson {

    /** Long values (an {@code env} map, a fat HTTP body) are cut for display. */
    private static final int MAX_VALUE_CHARS = 2_000;

    private RunInstanceJson() {}

    /**
     * The instance's own state, as pretty JSON. Never throws.
     *
     * @param json the workflow store's mapper, so the definition reads as it sits on disk
     */
    public static String of(StepInstance<?> instance, Exception error, ObjectMapper json) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("class", instance.getClass().getName());
        out.put("type", instance.getConfig() == null ? null : instance.getConfig().getType());
        out.put("name", instance.getConfig() == null ? null : instance.getConfig().getName());
        out.put("state", instance.getState() == null ? null : instance.getState().name());

        StepExecutionInfo info = instance.getStepExecutionInfo();
        if (info != null) {
            Map<String, Object> exec = new LinkedHashMap<>();
            exec.put("positionInStepContainer", info.getPositionInStepContainer());
            exec.put("startTime", info.getStartTime());
            exec.put("endTime", info.getEndTime());
            exec.put("durationInMs", info.getDurationInMs());
            exec.put("errorMessage", info.getErrorMessage());
            exec.put("logCount", info.getLogs() == null ? 0 : info.getLogs().size());
            out.put("execution", exec);
        }

        out.put("result", display(instance.getResult()));
        if (error != null) {
            out.put("error", error.getMessage());
        }
        out.put("config", instance.getConfig());

        try {
            return json.writeValueAsString(out);
        } catch (Exception ex) {
            return "{ \"error\": \"Cannot render step instance: " + ex.getMessage() + "\" }";
        }
    }

    /** Anything can end up in a variable, so the value is never trusted to be printable or bounded. */
    public static String display(Object value) {
        if (value == null) return "null";
        String text;
        try {
            text = String.valueOf(value);
        } catch (Exception ex) {
            return "<" + value.getClass().getSimpleName() + ": toString() failed>";
        }
        if (text.length() > MAX_VALUE_CHARS) {
            return text.substring(0, MAX_VALUE_CHARS)
                    + "… (" + text.length() + " chars, truncated)";
        }
        return text;
    }
}
