package ai.mindconnect.agent.session.api.port.in;

import ai.mindconnect.agent.session.api.domain.SessionEvent;

/**
 * Where session events go. Called in the order things happen within one
 * session. An implementation that throws loses its event and costs the
 * session nothing.
 *
 * <p>A caller subscribes one with {@link SessionService#subscribe} for a
 * session or with {@link TurnService#subscribe} for a turn, or hands one to
 * {@link SessionRuntime#start} to hear the turn it waits for. A plugin
 * contributes one to hear every session. {@link SessionEvent#typed()} gives an
 * event's typed form, {@link SessionEvent#as} one kind, a plugin's included.
 */
@FunctionalInterface
public interface SessionEventListener {

    void onEvent(SessionEvent event);
}
