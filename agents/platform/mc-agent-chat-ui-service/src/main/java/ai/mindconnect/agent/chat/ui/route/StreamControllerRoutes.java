package ai.mindconnect.agent.chat.ui.route;

import ai.mindconnect.ui.endpoint.UiRoute;
import ai.mindconnect.ui.model.UiTrigger;

/** Chat UI: the route of the stream cancel the chat's Spring controller answers, kept in step with it by a test. */
public final class StreamControllerRoutes {

    public static final UiRoute CANCEL = UiRoute.delete("/chat/api/streams/{channelId}");

    private StreamControllerRoutes() {
    }

    public static UiTrigger cancel(String channelId) {
        return CANCEL.trigger(channelId);
    }
}
