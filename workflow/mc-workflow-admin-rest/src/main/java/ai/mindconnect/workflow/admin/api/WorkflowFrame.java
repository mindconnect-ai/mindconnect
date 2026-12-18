package ai.mindconnect.workflow.admin.api;

import java.util.Locale;
import java.util.Optional;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * One frame of a workflow run's stream as a client reads it on the wire: a {@code type}, and the fields that
 * type uses. A frame goes out inside an {@link Envelope}, {@code {event: {type, …}}}, as every stream of
 * {@code /api} sends one. The field names and values are the contract with clients.
 */
public sealed interface WorkflowFrame {

    String type();

    /** The frame as every stream of {@code /api} sends one: {@code {event: {type, …}}}, without an SSE event name. */
    record Envelope(WorkflowFrame event) {

        /** On one line, as an SSE {@code data:} field holds it, whatever the mapper indents. */
        public String toJson(ObjectMapper mapper) throws JsonProcessingException {
            return mapper.writer().without(SerializationFeature.INDENT_OUTPUT).writeValueAsString(this);
        }
    }

    /**
     * A step began, finished or failed.
     *
     * @param step     the step's name, the editor's address
     * @param stepType the step's type, such as {@code halt} or {@code script}
     * @param error    why it failed; absent unless {@code state} is {@code error}
     */
    record Step(String type, String step, String stepType, State state,
                @JsonInclude(JsonInclude.Include.NON_ABSENT) Optional<String> error) implements WorkflowFrame {

        public static Step of(String step, String stepType, State state, String error) {
            return new Step("step", step, stepType, state, Optional.ofNullable(error));
        }
    }

    /** The run ended: the last frame, with what {@code POST …/run} answers ({@link WorkflowApiController.RunResult}). */
    record Result(String type, String outcome, String instanceId, String result, String error)
            implements WorkflowFrame {

        public static Result of(WorkflowApiController.RunResult run) {
            return new Result("result", run.outcome(), run.instanceId(), run.result(), run.error());
        }
    }

    /** Where a step stands, written in lower case. */
    enum State {
        RUNNING, FINISHED, ERROR;

        @JsonValue
        public String wire() {
            return name().toLowerCase(Locale.ROOT);
        }
    }
}
