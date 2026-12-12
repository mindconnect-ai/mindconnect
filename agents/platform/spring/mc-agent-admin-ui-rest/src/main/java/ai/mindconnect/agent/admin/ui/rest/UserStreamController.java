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

/** Admin UI shell: the endpoint every admin page attaches to for its live user stream. */
@RestController
public class UserStreamController {

    private static final long NO_TIMEOUT_THE_HEARTBEAT_COVERS_IDLE_TIME = 0L;

    private final UserStream userStream;

    private final ai.mindconnect.agent.scope.ScopeSupplier scope;

    public UserStreamController(UserStream userStream, ai.mindconnect.agent.scope.ScopeSupplier scope) {
        this.scope = scope;
        this.userStream = userStream;
    }

    @GetMapping(value = UserStream.STREAM_URL, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> stream(@CurrentUser UserId user) {
        SseEmitter emitter = new SseEmitter(NO_TIMEOUT_THE_HEARTBEAT_COVERS_IDLE_TIME);
        userStream.attach(emitter, user.value(), scope.namespace());
        emitter.onCompletion(() -> userStream.detach(emitter));
        emitter.onError(t -> userStream.detach(emitter));
        emitter.onTimeout(() -> userStream.detach(emitter));

        HttpHeaders headers = new HttpHeaders();
        headers.add("Sui-Stream-Channel", UserStream.CHANNEL_ID);
        headers.add("Sui-Stream-Label", "Live updates");
        return ResponseEntity.ok().headers(headers).body(emitter);
    }

}
