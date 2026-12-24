package ai.mindconnect.agent.api.rest.trace;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.trace.SessionTraceApiService;
import ai.mindconnect.agent.api.service.trace.TraceView;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** External REST API for the traced model calls of a session: what {@link SessionTraceApiService} does, as JSON. */
@Tag(name = "Traces", description = "The calls to a model a session made, as they were traced.")
@RestController
@RequestMapping("/api/sessions/{sessionId}/traces")
public class SessionTraceApiController {

    private final SessionTraceApiService sessionTraceApiService;

    public SessionTraceApiController(ManagementRuntime runtime) {
        this.sessionTraceApiService = new SessionTraceApiService(runtime);
    }

    @Operation(summary = "List the traced model calls of a session",
            description = "Those of the session and of the sub-agent sessions under it, without the request "
                    + "and response bodies. 503 (not_configured) where calls are not traced.")
    @GetMapping
    public ApiList<TraceView> getTraces(@PathVariable String sessionId) {
        return ApiList.of(sessionTraceApiService.getTraces(SessionId.of(sessionId)));
    }

    @Operation(summary = "Get a traced model call",
            description = "With the `requestJson` sent, the `responseEvents` received and the `errorBody` of a "
                    + "call that failed. 404 (not_found) for a call of another session.")
    @GetMapping("/{traceId}")
    public TraceView getTrace(@PathVariable String sessionId, @PathVariable String traceId) {
        return sessionTraceApiService.getTrace(SessionId.of(sessionId), traceId);
    }
}
