package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.access.domain.AccessAction;
import java.util.List;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.api.service.ApiError;
import io.swagger.v3.oas.annotations.Operation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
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
 * turn, see and take back what waits to be taken up — on the session's handle
 * ({@link ManagedSessionHandle}).
 *
 * <p>Every endpoint answers only the session's owner and the namespace's admins — anyone else's
 * session is a 404, like a missing one ({@link SessionAccess}).
 */
@RestController
@RequestMapping("/api/sessions/{sessionId}")
public class RunningTurnApiController {

    private static final Logger log = LoggerFactory.getLogger(RunningTurnApiController.class);

    /** The runtime in the request's scope: where a session is opened as a handle. */
    private final ScopedManagement scopedManagement;
    private final SessionAccess sessionAccess;

    public RunningTurnApiController(ScopedManagement scopedManagement, SessionAccess sessionAccess) {
        this.scopedManagement = scopedManagement;
        this.sessionAccess = sessionAccess;
    }

    @Operation(tags = "Sessions", summary = "Say something into the running turn",
            description = "The plain-text body is taken up by the session's running turn between two of "
                    + "its rounds, before the model is asked again; a turn that ends first hands it on as "
                    + "the session's next turn, so it is never lost. 204 when the turn took it; 404 with the "
                    + "code TURN_NOT_RUNNING when no turn runs — nothing happened, and the caller decides "
                    + "whether to send it with POST …/chat instead.")
    @PostMapping("/steer")
    public ResponseEntity<ApiError> steer(@PathVariable String sessionId, @RequestBody String message,
                                          @CurrentUser UserId caller) {
        boolean steered = opened(sessionId, caller, AccessAction.WRITE).steer(message).isPresent();
        log.info("POST /api/sessions/{}/steer → steered={}", sessionId, steered);
        return steered ? ResponseEntity.noContent().build()
                : ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiError.of(ApiError.Code.TURN_NOT_RUNNING, "No turn runs in session " + sessionId));
    }

    @Operation(tags = "Sessions", summary = "List what waits to be taken up",
            description = "Oldest first: the messages said into the running turn that no round has taken "
                    + "yet (STEERING), then the messages sent while a turn ran that wait for their own "
                    + "turn (FOLLOW_UP). Each with id, kind, turnId, content (parts with kind) and createdAt.")
    @GetMapping("/waiting-messages")
    public List<WaitingMessage> getWaitingMessages(@PathVariable String sessionId, @CurrentUser UserId caller) {
        return opened(sessionId, caller, AccessAction.READ).getWaitingMessages();
    }

    @Operation(tags = "Sessions", summary = "Take back a waiting message",
            description = "204 when it was taken back; 404 when it was taken up or started already, or "
                    + "is not known.")
    @DeleteMapping("/waiting-messages/{messageId}")
    public ResponseEntity<Void> withdrawMessage(@PathVariable String sessionId, @PathVariable String messageId,
                                                @CurrentUser UserId caller) {
        boolean withdrawn = opened(sessionId, caller, AccessAction.WRITE).withdrawMessage(messageId);
        log.info("DELETE /api/sessions/{}/waiting-messages/{} → withdrawn={}", sessionId, messageId, withdrawn);
        return withdrawn ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    /**
     * A handle on the session once the caller may do {@code action} with it ({@link SessionAccess#require}):
     * the handle asks the access policy again for the request's scope, whose user is the caller.
     */
    private ManagedSessionHandle opened(String sessionId, UserId caller, AccessAction action) {
        SessionId id = SessionId.of(sessionId);
        sessionAccess.require(id, caller, action);
        return scopedManagement.openExistingSession(id).orElseThrow(() ->
                new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND, "No such session"));
    }
}
