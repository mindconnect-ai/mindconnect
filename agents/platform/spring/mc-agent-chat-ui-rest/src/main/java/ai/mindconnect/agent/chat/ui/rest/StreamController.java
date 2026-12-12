package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.chat.service.ActiveStreams;
import ai.mindconnect.agent.chat.service.SessionStreams;
import ai.mindconnect.agent.chat.service.StreamBus;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Chat UI on Spring: the chat's streams under {@code /chat/api/streams} — list, cancel, and attach a page over
 * SSE with the catch-up of a running turn first — each only for the caller's own chats.
 */
@RestController
@RequestMapping("/chat/api/streams")
public class StreamController {

    private final ActiveStreams activeStreams;
    private final SessionStreams sessionStreams;
    private final SessionOwnership ownership;

    public StreamController(ActiveStreams activeStreams, SessionStreams sessionStreams, SessionOwnership ownership) {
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

    @DeleteMapping("/{channelId}")
    public ResponseEntity<Void> cancel(@PathVariable String channelId,
                                       @CurrentUser UserId user) {
        if (!owned(channelId, user)) return ResponseEntity.notFound().build();
        return activeStreams.cancel(channelId)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    @GetMapping(value = "/{channelId}/sse", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> resume(
            @PathVariable String channelId,
            @RequestParam(name = "lastSeq", defaultValue = "0") long lastSeq,
            @RequestParam(name = "from", required = false) Long from,
            @CurrentUser UserId user) {
        if (!owned(channelId, user)) return ResponseEntity.notFound().build();
        long cursor = from != null ? from : lastSeq;
        var bus = sessionStreams.bus(channelId);
        var handleOpt = activeStreams.findHandle(channelId);
        var emitter = new SseEmitter(0L);
        try {
            emitter.send(SseEmitter.event().comment("attached"));
        } catch (IOException e) {
            emitter.completeWithError(e);
            return ResponseEntity.ok().body(emitter);
        }
        var page = new SseEmitterSink(emitter);
        try {
            bus.attach(page, cursor, catchUp(channelId));
            sessionStreams.pageAttached(channelId, page);
        } catch (RuntimeException e) {
            bus.detach(page);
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

    private List<StreamBus.Event> catchUp(String channelId) {
        var prelude = new ArrayList<StreamBus.Event>();
        sessionStreams.catchUp(channelId).ifPresent(c -> {
            for (String card : c.cardPatches()) {
                prelude.add(new StreamBus.Event(0, "patch", card));
            }
            if (c.bubblePatch() != null) {
                prelude.add(new StreamBus.Event(0, "patch", c.bubblePatch()));
            }
            if (c.textPatch() != null) {
                prelude.add(new StreamBus.Event(0, "patch", c.textPatch()));
            }
        });
        return prelude;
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
