package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.management.domain.ManagedSessionEvent;
import ai.mindconnect.agent.chat.ui.common.ChatRuntime;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.ui.shared.LivePage;
import ai.mindconnect.agent.ui.shared.LiveParticipant;
import ai.mindconnect.agent.ui.shared.LiveRequest;
import ai.mindconnect.agent.ui.shared.LiveSubscription;

/**
 * Chat UI: what changes about the sessions of a page's user, sent to the page on the channel the chat's scripts
 * read: the rows of the chat's own history drawer and a voice conversation follow it.
 */
public final class SessionEventLiveParticipant implements LiveParticipant {

    public static final String CHANNEL = "user";

    private final SessionManagement sessionManagement;

    public SessionEventLiveParticipant(SessionManagement sessionManagement) {
        this.sessionManagement = sessionManagement;
    }

    /** The participant a host adds to its live stream, over the sessions the chat of {@code runtime} works on. */
    public static SessionEventLiveParticipant of(LocalManagementRuntime runtime) {
        return new SessionEventLiveParticipant(ChatRuntime.of(runtime).sessionManagement());
    }

    @Override
    public LiveSubscription attach(LiveRequest request, LivePage page) {
        Subscription subscription = sessionManagement.listen(request.user(),
                event -> page.send(CHANNEL, ManagedSessionEvent.of(event)));
        return subscription::close;
    }
}
