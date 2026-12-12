package ai.mindconnect.agent.chat.ui.stream;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiEventSink;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Chat UI stream: lists and stops the streams of the caller's own chats and attaches a page to one, with the catch-up
 * of a running turn first, then what it missed, then what comes.
 */
@UiEndpoint(name = "ChatStream", value = ChatStreamUiService.API, routes = "ai.mindconnect.agent.chat.ui.route")
public class ChatStreamUiService {

    public static final String API = "/chat/api/streams";

    private final ActiveStreams activeStreams;
    private final SessionStreams sessionStreams;
    private final SessionOwnership ownership;

    public ChatStreamUiService(ActiveStreams activeStreams, SessionStreams sessionStreams, SessionOwnership ownership) {
        this.activeStreams = activeStreams;
        this.sessionStreams = sessionStreams;
        this.ownership = ownership;
    }

    @UiGet
    public UiResponse list(@UiValue UserId user) {
        return UiResponse.json(activeStreams.snapshot().stream()
                .filter(handle -> owned(handle.channelId(), user))
                .map(handle -> Map.of("channelId", handle.channelId(), "label", handle.label(),
                        "returnHref", handle.returnHref(), "startedAt", handle.startedAt().toString()))
                .toList());
    }

    @UiDelete("/{channelId}")
    public UiResponse cancel(String channelId, @UiValue UserId user) {
        return owned(channelId, user) && activeStreams.cancel(channelId) ? UiResponse.noContent()
                : UiResponse.notFound();
    }

    @UiGet(value = "/{channelId}/sse", stream = true)
    public UiResponse resume(String channelId, @UiQuery(fallback = "0") long lastSeq, @UiValue UserId user) {
        if (!owned(channelId, user)) {
            return UiResponse.notFound();
        }
        var handle = activeStreams.findHandle(channelId);
        return UiResponse.stream(channelId, handle.map(ActiveStreams.Handle::label).orElse("Agent"),
                handle.map(ActiveStreams.Handle::returnHref).orElse(""), page -> attach(channelId, lastSeq, page));
    }

    private boolean owned(String channelId, UserId user) {
        return ownership.ownedByChannel(channelId, user).isPresent();
    }

    private void attach(String channelId, long cursor, UiEventSink page) {
        var bus = sessionStreams.bus(channelId);
        try {
            bus.attach(page, cursor, catchUp(channelId));
            sessionStreams.pageAttached(channelId, page);
        } catch (RuntimeException e) {
            bus.detach(page);
            page.close();
            throw e;
        }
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
}
