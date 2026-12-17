package ai.mindconnect.agent.api.rest.controller;


import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.api.service.session.RunningTurnApiService;
import ai.mindconnect.agent.api.service.session.SubmitTurnRequest;
import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.common.NotFoundException;
import io.swagger.v3.oas.annotations.Operation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * What a client does with a session while a turn runs in it, beside sending the next message
 * ({@code POST …/chat}, which waits as a follow-up) and cancelling: say something into the running
 * turn, see and take back what waits to be taken up ({@link RunningTurnApiService}).
 *
 * <p>Every endpoint answers only the session's owner and the namespace's admins — anyone else's
 * session is a 404, like a missing one.
 */
@RestController
@RequestMapping("/api/sessions/{sessionId}")
public class RunningTurnApiController {

    private static final Logger log = LoggerFactory.getLogger(RunningTurnApiController.class);

    private final RunningTurnApiService runningTurnApiService;

    public RunningTurnApiController(ManagementRuntime runtime) {
        this.runningTurnApiService = new RunningTurnApiService(runtime);
    }

    @Operation(tags = "Sessions", summary = "Say something into the running turn",
            description = "The body {\"message\": \"…\"}, chat's body in text alone, is taken up by the "
                    + "session's running turn between two of its rounds, before the model is asked again; a "
                    + "turn that ends first hands it on as the session's next turn, so it is never lost. 204 "
                    + "when the turn took it; 404 with the code turn_not_running when no turn runs — nothing "
                    + "happened, and the caller decides whether to send it with POST …/chat instead. 400 "
                    + "(invalid) for no text or for parts, 415 (invalid) for a body that is no JSON.")
    @PostMapping("/steer")
    public ResponseEntity<ApiError> steer(@PathVariable String sessionId, @RequestBody SubmitTurnRequest message) {
        boolean steered = runningTurnApiService.steer(SessionId.of(sessionId), message);
        log.info("POST /api/sessions/{}/steer → steered={}", sessionId, steered);
        return steered ? ResponseEntity.noContent().build()
                : ApiErrorAdvice.answer(ApiError.of(ApiError.Code.TURN_NOT_RUNNING, "No turn runs in session " + sessionId));
    }

    @Operation(tags = "Sessions", summary = "List what waits to be taken up",
            description = "Oldest first: the messages said into the running turn that no round has taken "
                    + "yet (steering), then the messages sent while a turn ran that wait for their own "
                    + "turn (follow_up). Each with id, kind, turnId, content (parts with kind) and createdAt.")
    @GetMapping("/waiting-messages")
    public ApiList<WaitingMessage> getWaitingMessages(@PathVariable String sessionId) {
        return ApiList.of(runningTurnApiService.getWaitingMessages(SessionId.of(sessionId)));
    }

    @Operation(tags = "Sessions", summary = "Take back a waiting message",
            description = "204 when it was taken back; 404 when it was taken up or started already, or "
                    + "is not known.")
    @DeleteMapping("/waiting-messages/{messageId}")
    public ResponseEntity<Void> withdrawMessage(@PathVariable String sessionId, @PathVariable String messageId) {
        boolean withdrawn = runningTurnApiService.withdrawMessage(SessionId.of(sessionId), messageId);
        log.info("DELETE /api/sessions/{}/waiting-messages/{} → withdrawn={}", sessionId, messageId, withdrawn);
        if (!withdrawn) throw new NotFoundException("No message " + messageId + " waits in session " + sessionId);
        return ResponseEntity.noContent().build();
    }
}
