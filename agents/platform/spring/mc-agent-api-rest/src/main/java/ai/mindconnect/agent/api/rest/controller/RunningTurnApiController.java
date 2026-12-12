package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.access.domain.AccessAction;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.api.service.dto.SessionResponse;
import ai.mindconnect.agent.api.service.dto.WaitingMessageJson;
import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.api.service.SessionTurns;
import ai.mindconnect.plugin.PluginRegistry;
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
 * turn, see and take back what waits to be taken up, branch off. The turn verbs are the turn
 * service's, by the session ({@link SessionTurns}); branching off is the session management's.
 *
 * <p>Every endpoint answers only the session's owner and the namespace's admins — anyone else's
 * session is a 404, like a missing one ({@link SessionAccess}).
 */
@RestController
@RequestMapping("/api/sessions/{sessionId}")
public class RunningTurnApiController {

    private static final Logger log = LoggerFactory.getLogger(RunningTurnApiController.class);

    private final SessionTurns sessionTurns;
    private final SessionManagement management;
    private final SessionAccess sessionAccess;

    public RunningTurnApiController(SessionTurns sessionTurns, PluginRegistry registry, SessionAccess sessionAccess) {
        this.sessionTurns = sessionTurns;
        this.management = registry.get(SessionManagement.class);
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
        Steering steering = sessionTurns.steer(accessible(sessionId, caller, AccessAction.WRITE), List.of(new ContentPart.Text(message)));
        log.info("POST /api/sessions/{}/steer → {}", sessionId, steering);
        return steering == Steering.ACCEPTED ? ResponseEntity.noContent().build()
                : ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiError.of(ApiError.Code.TURN_NOT_RUNNING, "No turn runs in session " + sessionId));
    }

    @Operation(tags = "Sessions", summary = "List what waits to be taken up",
            description = "Oldest first: the messages said into the running turn that no round has taken "
                    + "yet (STEERING), then the messages sent while a turn ran that wait for their own "
                    + "turn (FOLLOW_UP).")
    @GetMapping("/waiting-messages")
    public List<WaitingMessageJson> getWaitingMessages(@PathVariable String sessionId, @CurrentUser UserId caller) {
        return sessionTurns.getWaitingMessages(accessible(sessionId, caller, AccessAction.READ)).stream()
                .map(WaitingMessageJson::of).toList();
    }

    @Operation(tags = "Sessions", summary = "Take back a waiting message",
            description = "204 when it was taken back; 404 when it was taken up or started already, or "
                    + "is not known.")
    @DeleteMapping("/waiting-messages/{messageId}")
    public ResponseEntity<Void> withdrawMessage(@PathVariable String sessionId, @PathVariable String messageId,
                                                @CurrentUser UserId caller) {
        boolean withdrawn = sessionTurns.withdrawMessage(accessible(sessionId, caller, AccessAction.WRITE), messageId);
        log.info("DELETE /api/sessions/{}/waiting-messages/{} → withdrawn={}", sessionId, messageId, withdrawn);
        return withdrawn ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @Operation(tags = "Sessions", summary = "Branch off a session as its child",
            description = "A new session under this one with everything said so far, among its children; "
                    + "a running turn goes along with its message and the steps it has finished, and runs "
                    + "on only in this session.")
    @PostMapping("/fork-as-child")
    public SessionResponse forkAsChild(@PathVariable String sessionId, @CurrentUser UserId caller) {
        ManagedSession forked = management.forkAsChild(accessible(sessionId, caller, AccessAction.WRITE));
        log.info("POST /api/sessions/{}/fork-as-child → {}", sessionId, forked.id().value());
        return SessionResponse.of(forked, Optional.empty());
    }

    /** The session's id once the caller may do {@code action} with it ({@link SessionAccess#require}). */
    private SessionId accessible(String sessionId, UserId caller, AccessAction action) {
        SessionId id = SessionId.of(sessionId);
        sessionAccess.require(id, caller, action);
        return id;
    }
}
