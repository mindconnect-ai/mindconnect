package ai.mindconnect.agent.session.service;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnAgentContext;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.TurnAdmission;
import ai.mindconnect.agent.session.domain.TurnInput;
import ai.mindconnect.agent.session.domain.TurnRefusedException;
import ai.mindconnect.agent.session.port.out.ModelSettingsResolver;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.common.NotFoundException;

/**
 * Decides what a turn is before it runs: whether it may start at all and
 * with which model settings; it runs as the agent its session has now. The same for a turn a caller
 * submits and for one a tool hands its call to, which is why it is one
 * class. It only decides — the turn exists once its task is submitted.
 */
public final class TurnAcceptor {

    /** A turn that was accepted, and the message that opens it. */
    public record Accepted(Turn turn, TurnMessage userMessage) { }

    private final SessionStore sessionStore;
    private final Supplier<List<ModelSettingsResolver>> modelSettings;
    private final HookRunner hookRunner;

    public TurnAcceptor(SessionStore sessionStore,
                 Supplier<List<ModelSettingsResolver>> modelSettings, HookRunner hookRunner) {
        this.sessionStore = sessionStore;
        this.modelSettings = modelSettings;
        this.hookRunner = hookRunner;
    }

    /** Refuses at once what can be known at once: a session or an agent that does not exist, input a guard rejects. */
    public Accepted accept(TurnRequest submitted) {
        Session session = sessionStore.findById(submitted.sessionId()).orElseThrow(() ->
                new NotFoundException("There is no session " + submitted.sessionId().value()));
        TurnAdmission admission = hookRunner.run(SessionHook.TURN_INPUT, new TurnInput(session, submitted),
                input -> TurnAdmission.admit(input.request()));
        if (admission instanceof TurnAdmission.Refused refused) {
            throw new TurnRefusedException(refused.reason());
        }
        TurnRequest request = ((TurnAdmission.Admitted) admission).request();
        // Read again: a hook may have brought the session up to date.
        AgentDefinition agent = hookRunner.run(SessionHook.TURN_AGENT,
                TurnAgentContext.of(sessionStore.findById(session.id()).orElse(session)), TurnAcceptor::agentOf);
        Turn turn = new Turn(TurnId.random(), Optional.empty(), session.id(),
                agent.withModelSettings(ModelSettingsResolver.effective(agent.modelSettings(), session,
                        modelSettings.get())),
                TurnStatus.QUEUED, List.of(), Optional.empty(), Optional.empty());
        return new Accepted(turn, new TurnMessage(null, null, TurnMessage.Type.USER, request.input(), List.of(),
                request.metadata()));
    }

    /** The session's agent; a session without an agent cannot run a turn. */
    private static AgentDefinition agentOf(TurnAgentContext session) {
        if (session.agent() == null) {
            throw new IllegalArgumentException("Session " + session.sessionId().value() + " has no agent");
        }
        return session.agent();
    }
}
