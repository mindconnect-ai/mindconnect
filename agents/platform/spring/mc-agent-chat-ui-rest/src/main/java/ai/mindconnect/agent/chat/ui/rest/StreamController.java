package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.chat.ui.stream.ActiveStreams;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Chat UI on Spring: lists the streams of the caller's own chats as bare JSON and cancels one with 204, answers a
 * UI endpoint cannot give.
 */
@RestController
@RequestMapping("/chat/api/streams")
public class StreamController {

    private final ActiveStreams activeStreams;
    private final SessionOwnership ownership;

    public StreamController(ActiveStreams activeStreams, SessionOwnership ownership) {
        this.activeStreams = activeStreams;
        this.ownership = ownership;
    }

    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> list(@CurrentUser UserId user) {
        var streams = activeStreams.snapshot().stream()
                .filter(h -> owned(h.channelId(), user))
                .map(StreamController::serialize)
                .toList();
        return ResponseEntity.ok(streams);
    }

    @DeleteMapping("/{channelId}")
    public ResponseEntity<Void> cancel(@PathVariable String channelId,
                                       @CurrentUser UserId user) {
        if (!owned(channelId, user)) return ResponseEntity.notFound().build();
        return activeStreams.cancel(channelId)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    private boolean owned(String channelId, UserId user) {
        return ownership.ownedByChannel(channelId, user).isPresent();
    }

    private static Map<String, Object> serialize(ActiveStreams.Handle h) {
        return Map.of(
                "channelId",  h.channelId(),
                "label",      h.label(),
                "returnHref", h.returnHref(),
                "startedAt",  h.startedAt().toString()
        );
    }
}
