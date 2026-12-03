package ai.mindconnect.agent.session.port.in;

import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;

/**
 * Where session events go. Called in the order things happen within one
 * session. An implementation that throws loses its event and costs the
 * session nothing.
 *
 * <p>A caller subscribes one with {@link SessionService#subscribe} for a
 * session, follows a turn with {@link TurnService#follow}, or hands one to
 * {@link SessionRuntime#open(SessionSpec, SessionEventListener)} to hear a
 * session from its first moment. A plugin
 * contributes one to hear every session; contributed listeners are told in
 * their order ({@code Ordered}, else as installed). {@link SessionEvent#event()} gives an
 * event's typed form, {@link SessionEvent#as} one kind, a plugin's included.
 */
@FunctionalInterface
public interface SessionEventListener {

    void onEvent(SessionEvent event);
}
