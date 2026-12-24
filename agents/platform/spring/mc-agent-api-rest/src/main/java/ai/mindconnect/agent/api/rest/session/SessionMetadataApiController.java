package ai.mindconnect.agent.api.rest.session;

import java.util.Map;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.session.SessionApiService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.filestore.port.out.FileStore;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** External REST API for what clients keep about a session: its metadata, key by key. */
@Tag(name = "Sessions")
@RestController
@RequestMapping("/api/sessions/{sessionId}/metadata")
public class SessionMetadataApiController {

    /** What {@code PUT} takes: the value to keep under the key. */
    public record ValueBody(Object value) {
    }

    private final SessionApiService sessionApiService;

    public SessionMetadataApiController(ManagementRuntime runtime) {
        this.sessionApiService = new SessionApiService(runtime, runtime.get(FileStore.class));
    }

    @Operation(summary = "Get the metadata of a session",
            description = "What clients keep about the session under keys of their own. The chat keeps the "
                    + "section a session is filed in as `chatSection`.")
    @GetMapping
    public Map<String, Object> getMetadata(@PathVariable String sessionId) {
        return sessionApiService.getMetadata(SessionId.of(sessionId));
    }

    @Operation(summary = "Set one entry of a session's metadata",
            description = "Body {value}. Answers the metadata as it is now. To file a chat in a section, set "
                    + "`chatSection` to the section's name, or to an empty text to take it out.")
    @PutMapping("/{key}")
    public Map<String, Object> setMetadata(@PathVariable String sessionId, @PathVariable String key,
                                           @RequestBody ValueBody body) {
        return sessionApiService.setMetadata(SessionId.of(sessionId), key, body.value());
    }
}
