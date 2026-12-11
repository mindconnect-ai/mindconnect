package ai.mindconnect.agent.management.service;

import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SubAgentInheritance;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.hook.BeforeOutcome;

/**
 * What a session on a stored agent needs of the runtime: its agent kept as the session took it, also for
 * a session stored before sessions kept their agent, and sub-agents of their own.
 */
public final class StoredAgentSessions {

    private StoredAgentSessions() {
    }

    public static void install(PluginRegistry registry) {
        // A sub-agent works where its caller works; what the installation keeps of the caller's session
        // alone — the stored agent it came from, its title, its attachments — stays the caller's.
        registry.provideDefault(SubAgentInheritance.class, () -> Set.of(Session.WORKING_DIRECTORY,
                Session.ADDITIONAL_DIRECTORIES)::contains);
        // However a turn is started, a session stored when it still followed its agent takes the agent as it
        // is now, once, before the turn takes its agent from the session; any other keeps its own.
        // Made at the first turn: the repositories are there once every plugin is installed.
        AtomicReference<AgentPin> pin = new AtomicReference<>();
        registry.before(SessionHook.TURN_INPUT, input -> {
            pin.updateAndGet(made -> made != null ? made
                    : new AgentPin(registry.get(SessionRepository.class), registry.get(AgentRepository.class)))
                    .kept(input.session());
            return BeforeOutcome.proceed(input);
        });
    }
}
