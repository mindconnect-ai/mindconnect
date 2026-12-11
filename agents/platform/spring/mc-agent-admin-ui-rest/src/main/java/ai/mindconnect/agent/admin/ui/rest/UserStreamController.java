package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.admin.service.UserStream;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * The live feed every admin page attaches to: the task board and the user's
 * own session events on one connection.
 */
@RestController
public class UserStreamController {

    private final UserStream userStream;

    private final ai.mindconnect.agent.scope.ScopeSupplier scope;

    public UserStreamController(UserStream userStream, ai.mindconnect.agent.scope.ScopeSupplier scope) {
        this.scope = scope;
        this.userStream = userStream;
    }

    @GetMapping(value = UserStream.STREAM_URL, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> stream(@CurrentUser UserId user) {
        // Long-lived: it outlives every turn and every navigation. Idle time
        // is covered by the heartbeat.
        SseEmitter emitter = new SseEmitter(0L);
        userStream.attach(emitter, user.value(), scope.namespace());
        emitter.onCompletion(() -> userStream.detach(emitter));
        emitter.onError(t -> userStream.detach(emitter));
        emitter.onTimeout(() -> userStream.detach(emitter));

        HttpHeaders headers = new HttpHeaders();
        headers.add("Sui-Stream-Channel", UserStream.CHANNEL_ID);
        headers.add("Sui-Stream-Label", "Live updates");
        return ResponseEntity.ok().headers(headers).body(emitter);
    }

    /** The same identity the chat and the task manager use — the fixed dev user with auth off. */
}
