package ai.mindconnect.agent.session.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.domain.TurnRequest;
import ai.mindconnect.agent.session.api.domain.TurnStatus;
import ai.mindconnect.agent.session.api.domain.SessionHook;
import ai.mindconnect.agent.session.api.domain.TurnAdmission;
import ai.mindconnect.agent.session.api.domain.TurnInput;
import ai.mindconnect.agent.session.api.domain.TurnRefusedException;
import ai.mindconnect.agent.session.api.port.out.ModelSettingsResolver;
import ai.mindconnect.agent.session.api.port.out.SessionStore;

/**
 * Decides what a turn is before it runs: whether it may start at all and
 * with which model settings; it runs as the agent its session has now. The same for a turn a caller
 * submits and for one a tool hands its call to, which is why it is one
 * class. It only decides — the turn exists once its task is submitted.
 */
public final class TurnAcceptor {

    /** A turn that was accepted, and the message that opens it. */
    public record Accepted(Turn turn, TurnMessage userMessage) { }

    private final SessionStore sessions;
    private final Supplier<List<ModelSettingsResolver>> modelSettings;
    private final HookRunner hooks;

    public TurnAcceptor(SessionStore sessions,
                 Supplier<List<ModelSettingsResolver>> modelSettings, HookRunner hooks) {
        this.sessions = sessions;
        this.modelSettings = modelSettings;
        this.hooks = hooks;
    }

    /** Refuses at once what can be known at once: a session or an agent that does not exist, input a guard rejects. */
    public Accepted accept(TurnRequest submitted) {
        Session session = sessions.find(submitted.sessionId()).orElseThrow(() ->
                new IllegalArgumentException("There is no session " + submitted.sessionId().value()));
        TurnAdmission admission = hooks.run(SessionHook.TURN_INPUT, new TurnInput(session, submitted),
                input -> new TurnAdmission.Admitted(input.request()));
        if (admission instanceof TurnAdmission.Refused refused) {
            throw new TurnRefusedException(refused.reason());
        }
        TurnRequest request = ((TurnAdmission.Admitted) admission).request();
        // Read again: a hook may have brought the session up to date, as management does with a stored agent.
        AgentDefinition agent = agentOf(sessions.find(session.id()).orElse(session));
        Turn turn = new Turn(TurnId.of(UUID.randomUUID().toString()), null, session.id(),
                agent.withModelSettings(modelSettingsOf(session, agent)),
                TurnStatus.QUEUED, List.of(), Optional.empty(), Optional.empty());
        return new Accepted(turn, new TurnMessage(null, null, TurnMessage.Type.USER, request.input(), List.of(),
                request.metadata()));
    }

    /** The session's agent; a session kept from before every session had one cannot run a turn. */
    private static AgentDefinition agentOf(Session session) {
        if (session.agent() == null) {
            throw new IllegalArgumentException("Session " + session.id().value() + " has no agent");
        }
        return session.agent();
    }

    /** The layers laid over each other, strongest first: the agent's, then what the resolvers add. */
    private ModelSettings modelSettingsOf(Session session, AgentDefinition agent) {
        List<ModelSettings> layers = new ArrayList<>(List.of(agent.modelSettings()));
        modelSettings.get().forEach(resolver -> layers.addAll(resolver.layers(session)));
        ModelSettings effective = ModelSettings.NONE;
        for (ModelSettings layer : layers.reversed()) {
            effective = layer.over(effective);
        }
        return effective;
    }
}
