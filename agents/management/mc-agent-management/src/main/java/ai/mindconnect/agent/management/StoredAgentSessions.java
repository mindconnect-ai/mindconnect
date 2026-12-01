package ai.mindconnect.agent.management;

import java.util.Set;

import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SubAgentInheritance;
import ai.mindconnect.plugin.BeforeOutcome;
import ai.mindconnect.plugin.PluginRegistry;

/** What a session on a stored agent needs of the runtime: that agent as it stands now, and sub-agents of their own. */
final class StoredAgentSessions {

    private StoredAgentSessions() {
    }

    static void install(PluginRegistry registry) {
        // A sub-agent works where its caller works; what the installation keeps of the caller's session
        // alone — the stored agent it follows, its title, its attachments — stays the caller's.
        registry.provideDefault(SubAgentInheritance.class, () -> Set.of(Session.WORKING_DIRECTORY,
                Session.ADDITIONAL_DIRECTORIES)::contains);
        // However a turn is started, a session that refers to a stored agent runs on that agent as it stands
        // now: the session's copy is brought up to date before the turn takes its agent from the session.
        registry.before(SessionHook.TURN_INPUT, input -> {
            Session session = input.session();
            registry.get(SessionManagement.class).agentOf(session.id())
                    .filter(current -> !current.equals(session.agent()))
                    .ifPresent(current -> registry.get(SessionRepository.class)
                            .update(session.id(), stored -> stored.withAgent(current)));
            return BeforeOutcome.proceed(input);
        });
    }
}
