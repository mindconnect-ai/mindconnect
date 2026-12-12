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

    public static final String API = "/chat/streams";

    private final RunningTurnStreamRegistry runningTurnStreams;
    private final ChatStreamBusRegistry streamBuses;
    private final SessionOwnership ownership;

    public ChatStreamUiService(RunningTurnStreamRegistry runningTurnStreams, ChatStreamBusRegistry streamBuses, SessionOwnership ownership) {
        this.runningTurnStreams = runningTurnStreams;
        this.streamBuses = streamBuses;
        this.ownership = ownership;
    }

    @UiGet
    public UiResponse list(@UiValue UserId user) {
        return UiResponse.json(runningTurnStreams.snapshot().stream()
                .filter(handle -> owned(handle.channelId(), user))
                .map(handle -> Map.of("channelId", handle.channelId(), "label", handle.label(),
                        "returnHref", handle.returnHref(), "startedAt", handle.startedAt().toString()))
                .toList());
    }

    @UiDelete("/{channelId}")
    public UiResponse cancel(String channelId, @UiValue UserId user) {
        return owned(channelId, user) && runningTurnStreams.cancel(channelId) ? UiResponse.done()
                : UiResponse.notFound();
    }

    @UiGet(value = "/{channelId}/sse", stream = true)
    public UiResponse resume(String channelId, @UiQuery(fallback = "0") long lastSeq, @UiValue UserId user) {
        if (!owned(channelId, user)) {
            return UiResponse.notFound();
        }
        var handle = runningTurnStreams.findHandle(channelId);
        return UiResponse.stream(channelId, handle.map(RunningTurnStreamRegistry.Handle::label).orElse("Agent"),
                handle.map(RunningTurnStreamRegistry.Handle::returnHref).orElse(""), page -> attach(channelId, lastSeq, page));
    }

    private boolean owned(String channelId, UserId user) {
        return ownership.ownedByChannel(channelId, user).isPresent();
    }

    private void attach(String channelId, long cursor, UiEventSink page) {
        var bus = streamBuses.bus(channelId);
        try {
            bus.attach(page, cursor, catchUp(channelId));
            streamBuses.pageAttached(channelId, page);
        } catch (RuntimeException e) {
            bus.detach(page);
            page.close();
            throw e;
        }
    }

    private List<StreamBus.Event> catchUp(String channelId) {
        var prelude = new ArrayList<StreamBus.Event>();
        streamBuses.catchUp(channelId).ifPresent(c -> {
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
