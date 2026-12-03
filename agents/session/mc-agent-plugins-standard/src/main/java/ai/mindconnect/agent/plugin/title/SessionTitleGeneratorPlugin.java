package ai.mindconnect.agent.plugin.title;

import java.util.Map;

import ai.mindconnect.agent.session.domain.BackgroundModel;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.BackgroundWork;
import ai.mindconnect.agent.session.port.out.BackgroundWorker;
import ai.mindconnect.agent.session.port.out.SessionEventPublisher;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Session titles: once a session's first turn is through, a title is found
 * for it in the background, so that a list of sessions reads as more than
 * ids. The user does not wait for it; that the session has its title is told as
 * {@code SessionLifecycleEvent.Renamed}.
 */
public final class SessionTitleGeneratorPlugin implements Plugin {

    /** The key in a session's metadata that holds its title. A session that has one is given no other. */
    public static final String TITLE = SessionTitleGeneratorWorker.TITLE;

    @Override
    public String name() {
        return "session-title";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.contribute(BackgroundWorker.class, new SessionTitleGeneratorWorker(
                registry.supplier(SessionStore.class), registry,
                registry.supplier(SessionEventPublisher.class), () -> registry.find(BackgroundModel.class)));

        registry.listen(SessionHook.TURN_END, (context, turn) -> {
            // A child session is a sub-agent's workspace; nobody lists it.
            if (turn.status() == TurnStatus.COMPLETED
                    && context.session().parentId().isEmpty()
                    && !context.session().metadata().containsKey(SessionTitleGeneratorWorker.TITLE)) {
                registry.get(BackgroundWork.class).submit(SessionTitleGeneratorWorker.NAME,
                        Map.of(SessionTitleGeneratorWorker.SESSION_ID, context.session().id().value()));
            }
        });
    }
}
