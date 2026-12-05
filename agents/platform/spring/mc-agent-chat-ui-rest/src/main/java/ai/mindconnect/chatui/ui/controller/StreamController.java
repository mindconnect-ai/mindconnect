package ai.mindconnect.chatui.ui.controller;

import ai.mindconnect.chatui.service.ActiveStreams;
import ai.mindconnect.chatui.service.SessionOwnership;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import ai.mindconnect.agentrest.auth.CurrentUser;
import ai.mindconnect.agent.UserId;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

/**
 * The chat's streams by channel id: list, look up, cancel, and attach over SSE.
 *
 * <p>A channel is a chat session's, so the endpoints answer only for channels
 * whose session belongs to the caller (see {@link SessionOwnership}).
 */
@RestController
@RequestMapping("/chat/api/streams")
public class StreamController {

    private final ActiveStreams activeStreams;

    private final ai.mindconnect.chatui.service.SessionStreams sessionStreams;

    private final SessionOwnership ownership;

    @Autowired
    public StreamController(ActiveStreams activeStreams,
                            ai.mindconnect.chatui.service.SessionStreams sessionStreams,
                            SessionOwnership ownership) {
        this.activeStreams = activeStreams;
        this.sessionStreams = sessionStreams;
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

    @GetMapping("/{channelId}")
    public ResponseEntity<Map<String, Object>> get(@PathVariable String channelId,
                                                   @CurrentUser UserId user) {
        if (!owned(channelId, user)) return ResponseEntity.notFound().build();
        return activeStreams.findHandle(channelId)
                .map(h -> ResponseEntity.ok(serialize(h)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /** Cooperative: 204 once the cancel is dispatched, 404 if no such stream is registered. */
    @DeleteMapping("/{channelId}")
    public ResponseEntity<Void> cancel(@PathVariable String channelId,
                                       @CurrentUser UserId user) {
        if (!owned(channelId, user)) return ResponseEntity.notFound().build();
        return activeStreams.cancel(channelId)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    /**
     * Replays the buffered events after the cursor, then follows the live
     * feed, so a reloaded page or a second tab sees the running turn.
     */
    @GetMapping(value = "/{channelId}/sse", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> resume(
            @PathVariable String channelId,
            @RequestParam(name = "lastSeq", defaultValue = "0") long lastSeq,
            @RequestParam(name = "from", required = false) Long from,
            @CurrentUser UserId user) {
        if (!owned(channelId, user)) return ResponseEntity.notFound().build();
        // `from` wins: the renderer knows what its page shows, while the
        // client appends lastSeq=0 blindly and would replay APPENDs.
        long cursor = from != null ? from : lastSeq;

        // No 404 when nothing is running: a client attaches so that it is
        // already listening when a turn starts.
        var bus = sessionStreams.bus(channelId);
        var handleOpt = activeStreams.findHandle(channelId);

        // The connection outlives the turns; the heartbeat covers idle time.
        var emitter = new SseEmitter(0L);

        // Commit the response now: on a quiet session the first event is the
        // heartbeat, 25 s away, and until then the client does not know it
        // holds this connection.
        try {
            emitter.send(SseEmitter.event().comment("attached"));
        } catch (java.io.IOException e) {
            emitter.completeWithError(e);
            return ResponseEntity.ok().body(emitter);
        }

        // A client arriving mid-turn has no streaming bubble or live cards in
        // its DOM, so every cumulative REPLACE would land nowhere; the
        // catch-up frames create them.
        var prelude = new java.util.ArrayList<ai.mindconnect.chatui.service.StreamBus.Event>();
        sessionStreams.catchUp(channelId).ifPresent(c -> {
            for (String card : c.cardPatches()) {
                prelude.add(new ai.mindconnect.chatui.service.StreamBus.Event(0, "patch", card));
            }
            if (c.bubblePatch() != null) {
                prelude.add(new ai.mindconnect.chatui.service.StreamBus.Event(0, "patch", c.bubblePatch()));
            }
            if (c.textPatch() != null) {
                prelude.add(new ai.mindconnect.chatui.service.StreamBus.Event(0, "patch", c.textPatch()));
            }
        });
        emitter.onCompletion(() -> bus.detach(emitter));
        emitter.onError(t -> bus.detach(emitter));
        emitter.onTimeout(() -> bus.detach(emitter));
        try {
            bus.attach(emitter, cursor, prelude);
            sessionStreams.pageAttached(channelId, emitter);
        } catch (RuntimeException e) {
            // The emitter is never handed to the response, so no callback and no failed heartbeat would let go of it.
            bus.detach(emitter);
            throw e;
        }

        var headers = new HttpHeaders();
        headers.add("Sui-Stream-Channel", channelId);
        headers.add("Sui-Stream-Return-Href",
                handleOpt.map(ActiveStreams.Handle::returnHref).orElse(""));
        headers.add("Sui-Stream-Label",
                handleOpt.map(ActiveStreams.Handle::label).orElse("Agent"));
        return ResponseEntity.ok().headers(headers).body(emitter);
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
